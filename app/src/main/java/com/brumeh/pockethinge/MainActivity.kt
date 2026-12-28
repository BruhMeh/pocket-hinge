package com.brumeh.pockethinge

import androidx.compose.runtime.remember
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import android.content.Context
import android.os.Bundle
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.foundation.onFocusedBoundsChanged
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.LocalFocusManager
import com.brumeh.pockethinge.ui.HintBar
import com.brumeh.pockethinge.ui.openConfirms
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.ui.Alignment
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Monitor
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.launch
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.platform.LocalView
import android.view.ViewGroup
import android.view.ViewTreeObserver
import kotlinx.coroutines.delay
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.zIndex
import com.brumeh.pockethinge.ui.focusRing
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.runtime.CompositionLocalProvider
import com.brumeh.pockethinge.ui.HomeScreen
import com.brumeh.pockethinge.ui.LocalPageStart
import com.brumeh.pockethinge.ui.LocalRailShown
import com.brumeh.pockethinge.ui.LocalPageControls
import com.brumeh.pockethinge.ui.PageControls
import com.brumeh.pockethinge.ui.FirstPress
import com.brumeh.pockethinge.ui.FocusLook
import com.brumeh.pockethinge.ui.firstPress
import com.brumeh.pockethinge.ui.holdsFocus
import com.brumeh.pockethinge.ui.onScreenOrder
import com.brumeh.pockethinge.ui.runningStop
import com.brumeh.pockethinge.ui.Arrival
import com.brumeh.pockethinge.ui.arrival
import com.brumeh.pockethinge.ui.showFocusAfterTouch
import com.brumeh.pockethinge.ui.placeQuietly
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.platform.LocalDensity
import com.brumeh.pockethinge.ui.HomeViewModel
import com.brumeh.pockethinge.ui.OnboardingScreen
import com.brumeh.pockethinge.ui.SettingsScreen
import com.brumeh.pockethinge.ui.InputScreen
import com.brumeh.pockethinge.ui.ScreensScreen
import com.brumeh.pockethinge.ui.PanelScreen
import com.brumeh.pockethinge.ui.TouchScreen
import com.brumeh.pockethinge.ui.AppsScreen
import com.brumeh.pockethinge.ui.GuidesScreen
import com.brumeh.pockethinge.ui.theme.PocketHingeTheme

enum class Screen { HOME, INPUT, SCREENS, APPS, GUIDES, TOUCH, PANEL, SETTINGS, SETUP }

class MainActivity : ComponentActivity() {
    /**
     * Hinge's pages live on the top screen. Opened on the bottom (another app's shortcut, a launch
     * that lands where the tap was), it would take the focus there and the game on top stops: it
     * reopens on the top screen and its bottom task goes. Bottom-only mode makes the bottom panel
     * display 0, so this never loops.
     */
    private fun toTopScreen(): Boolean {
        val id = display?.displayId ?: return false
        if (id == android.view.Display.DEFAULT_DISPLAY) return false
        val again = android.content.Intent(intent).setClass(this, MainActivity::class.java)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
        startActivity(again, android.app.ActivityOptions.makeBasic().setLaunchDisplayId(android.view.Display.DEFAULT_DISPLAY).toBundle())
        finishAndRemoveTask()
        return true
    }

    override fun onResume() {
        super.onResume()
        topBackOn()
        // A task brought to the bottom while Hinge was open (the launch lands where it was asked).
        toTopScreen()
    }

    override fun onTopResumedActivityChanged(isTopResumedActivity: Boolean) {
        super.onTopResumedActivityChanged(isTopResumedActivity)
        if (isTopResumedActivity) topBackOn()
    }

    /**
     * Hinge opened (or brought forward, which gives it the focus) while its top-off holds the top's panel
     * off: Hinge's page is on that dark screen, so opening Hinge is a way back and both screens come on.
     */
    private fun topBackOn() {
        val off = (application as PocketHingeApp).screenOff
        if (off.topPoweredOff()) off.bothOnAsync()
    }

    /** A section the launch asks for (the panel's Keyboard tile opens Input); cleared once shown. */
    private val asked = mutableStateOf<Screen?>(null)

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        asked.value = sectionOf(intent)
    }

    /** Moves to the previous (-1) or next (1) open section; set while the sections are shown. */
    private var sectionStep: ((Int) -> Unit)? = null

    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (toTopScreen()) return
        if (savedInstanceState == null) asked.value = sectionOf(intent)
        enableEdgeToEdge()
        val prefs = getSharedPreferences("ui", Context.MODE_PRIVATE)
        setContent {
            PocketHingeTheme {
                val home: HomeViewModel = viewModel()
                val hs by home.state.collectAsStateWithLifecycle()
                var screen by rememberSaveable {
                    mutableStateOf(if (prefs.getBoolean(KEY_ONBOARDED, false)) Screen.HOME else Screen.SETUP)
                }
                // Opened again from the home screen: straight to the access step.
                var setupAtAccess by rememberSaveable { mutableStateOf(false) }
                LaunchedEffect(Unit) { if (!hs.backends.checked) home.refresh() }
                val toHome = { screen = Screen.HOME }
                val want = asked.value
                LaunchedEffect(want) {
                    // Not before the first-run steps are done.
                    if (want != null && screen != Screen.SETUP) screen = want
                    asked.value = null
                }
                val toAccess = {
                    setupAtAccess = true
                    screen = Screen.SETUP
                }
                BackHandler(enabled = screen != Screen.HOME && screen != Screen.SETUP) { toHome() }
                // A link between Apps and Guides opens the other section on its page.
                val link by home.goTo.collectAsStateWithLifecycle()
                val backLabel by home.backLabel.collectAsStateWithLifecycle()
                LaunchedEffect(link) { link?.let { screen = it.first; home.goTo.value = null } }

                val content: @Composable () -> Unit = {
                    when (screen) {
                        Screen.SETUP -> OnboardingScreen(
                            vm = home,
                            startAtAccess = setupAtAccess,
                            onFinish = { target ->
                                prefs.edit { putBoolean(KEY_ONBOARDED, true) }
                                screen = target
                            },
                        )
                        Screen.HOME -> HomeScreen(home, onSetup = toAccess)
                        Screen.INPUT -> InputScreen(home)
                        Screen.SCREENS -> ScreensScreen(home)
                        Screen.APPS -> AppsScreen(home)
                        Screen.GUIDES -> GuidesScreen(home)
                        Screen.TOUCH -> TouchScreen(home)
                        Screen.PANEL -> PanelScreen(home)
                        Screen.SETTINGS -> SettingsScreen(home, onSetup = toAccess)
                    }
                }
                // L1/R1 walk the open sections, as on handheld front-ends; not during setup.
                DisposableEffect(Unit) {
                    sectionStep = { step ->
                        val open = SECTIONS.map { it.first }
                        val i = open.indexOf(screen)
                        if (i >= 0) screen = open[(i + step).mod(open.size)]
                    }
                    onDispose { sectionStep = null }
                }
                // The top screen is landscape: there the sections stay one press away.
                val cfg = LocalConfiguration.current
                // Semantics only (invisible): exposes Modifier.testTag as a resource-id for uiautomator.
                Box(Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }) {
                    if (screen != Screen.SETUP && cfg.screenWidthDp > cfg.screenHeightDp) {
                        var railOpen by remember { mutableStateOf(false) }
                        // The rail only takes focus from a D-pad Left, so the first focus has to be
                        // sent to the page: at start, after each section change, and on the first
                        // D-pad press (the app opens in touch mode, where a focus request is dropped).
                        val page = remember { FocusRequester() }
                        val railItems = remember { SECTIONS.associate { it.first to FocusRequester() } }
                        // Set while the page sends focus into the rail on purpose (see leftGoesToRail).
                        val railAsked = remember { booleanArrayOf(false) }
                        val focusManager = LocalFocusManager.current
                        // The focused control in the page, from its own focus events (null outside the page).
                        val focusedInPage = remember { arrayOfNulls<LayoutCoordinates>(1) }
                        val pageCoords = remember { arrayOfNulls<LayoutCoordinates>(1) }
                        val pageStart = remember { mutableStateOf<FocusRequester?>(null) }
                        val view = LocalView.current
                        // Not in touch mode: then only a text field can take focus, so a section's first focus
                        // landed in Input's "Try it here" and opened the keyboard. L1/R1 and A keep touch mode
                        // (Android leaves it only for navigation keys); the first D-pad press places focus below.
                        val focusScope = androidx.compose.runtime.rememberCoroutineScope()
                        val controls = remember { PageControls() }
                        val focusPage = {
                            if (!view.isInTouchMode) {
                                // An arrival: the page may go to its top for it (ArrivalTop).
                                controls.top.placed()
                                val before = focusedInPage[0]
                                // The named start; when it cannot take focus now (disabled, not composed yet) or none is named,
                                // the page's first control; with none at all, the pane itself.
                                val start = pageStart.value
                                controls.paneStop.value = false
                                val landed = arrival(
                                    start = { start != null && runCatching { start.requestFocus() }.isSuccess && start.holdsFocus() },
                                    first = controls::focusFirst,
                                )
                                if (landed == Arrival.PANE) {
                                    controls.paneStop.value = true
                                    focusScope.launch { withFrameNanos { }; runCatching { controls.paneFocus.requestFocus() } }
                                }
                                val at = android.os.SystemClock.uptimeMillis()
                                val previous = com.brumeh.pockethinge.ui.clickGuard.arm(at)
                                // Placed again on the control that has it (a page start named late): the guard must not
                                // start over. Focus events arrive after the next apply, so look two frames later.
                                if (before != null) focusScope.launch {
                                    withFrameNanos { }
                                    withFrameNanos { }
                                    if (focusedInPage[0] === before) com.brumeh.pockethinge.ui.clickGuard.takeBack(previous, at)
                                }
                            }
                        }
                        // Focus is still where it was placed: no key pressed since. Only then may a start the page
                        // names later (with its data) move it; a reload that names it again must not move a user's focus.
                        val placed = remember { booleanArrayOf(false) }
                        val pageHasFocus = remember { booleanArrayOf(false) }
                        // A control is whole on screen inside the pane less its ring, and less the fade at the foot.
                        val density = LocalDensity.current
                        val ringRoom = with(density) { FocusLook.REACH.dp.toPx() }
                        val footRoom = with(density) { (FocusLook.REACH + FADE_DP).dp.toPx() }
                        // A control that has the focus and is whole on screen (a text field that was tapped) keeps it.
                        val keptNow = {
                            val shown = controls.shown(ringRoom, footRoom)
                            val f = focusedInPage[0]?.takeIf { pageHasFocus[0] && it.isAttached }
                            shown != null && f != null && onScreenOrder(
                                listOf(f.boundsInWindow()), listOf(androidx.compose.ui.geometry.Size(f.size.width.toFloat(), f.size.height.toFloat())), shown, null,
                            ).isNotEmpty()
                        }
                        // The first key after a touch only shows the focus: on the running round's Stop; else the page's start if
                        // it is whole on screen, else the topmost control that is; with none, the page back at its top and its start.
                        // A page of text only stays where it is.
                        // Whatever it placed is the user's focus now: a start the page names later (its data) never moves it.
                        // [keepAt]: the control that had the focus when touch mode ended, read then: Android's handover to the
                        // window's first control names that one in controls.keep before this runs.
                        val placeAfterTouch = { kept: Boolean, keepAt: FocusRequester? ->
                            placed[0] = false
                            controls.top.cancel()
                            // Kept: leaving touch mode gave the window's first control the focus meanwhile; it goes back.
                            if (kept && !railOpen) placeQuietly(focusScope) { keepAt?.let { r -> runCatching { r.requestFocus() }; r.holdsFocus() } ?: false }
                            if (railOpen) com.brumeh.pockethinge.ui.quietPlace = false
                            if (!railOpen && !kept) {
                                val stop = runningStop.value?.focus
                                val shown = controls.shown(ringRoom, footRoom)
                                // On a control already whole on screen: nothing scrolls for it.
                                val done = placeQuietly(focusScope) {
                                    (stop != null && runCatching { stop.requestFocus() }.isSuccess && stop.holdsFocus()) ||
                                        (shown != null && controls.focusOnScreen(shown, pageStart.value))
                                }
                                if (!done) focusScope.launch {
                                    // A page of text only has no control to go back to: it stays where it was read.
                                    val textPage = controls.isEmpty
                                    if (!textPage) controls.scroll?.scrollTo(0)
                                    focusPage()
                                    if (textPage) controls.top.cancel()
                                    placed[0] = false
                                }
                            }
                        }
                        // Set while this activity itself leaves touch mode for that key: its listener leaves it alone.
                        val ownLeave = remember { booleanArrayOf(false) }
                        DisposableEffect(Unit) {
                            val show: () -> Unit = {
                                controls.top.cancel()
                                com.brumeh.pockethinge.ui.quietPlace = true
                                val kept = keptNow()
                                val keepAt = controls.keep
                                // A and Start keep touch mode, where clickables refuse focus: leave it first.
                                if (view.isInTouchMode) {
                                    ownLeave[0] = true
                                    try { view.requestFocusFromTouch() } finally { ownLeave[0] = false }
                                }
                                // Posted: until Compose has seen the mode change, its clickables refuse focus.
                                view.post { placeAfterTouch(kept, keepAt) }
                            }
                            showFocusAfterTouch = show
                            onDispose { if (showFocusAfterTouch === show) showFocusAfterTouch = null }
                        }
                        // A page opened inside a section (an app's, a game's) and the way back count as a section change.
                        LaunchedEffect(screen, backLabel) {
                            if (!railOpen) {
                                delay(120)
                                focusPage()
                                placed[0] = true
                            }
                        }
                        // A card that went away with the focused button: the page's start as it is now, if focus was in that card.
                        LaunchedEffect(com.brumeh.pockethinge.ui.pageRefocus.intValue) {
                            if (com.brumeh.pockethinge.ui.pageRefocus.intValue == 0 || railOpen) return@LaunchedEffect
                            // After the start the page names once the card is gone.
                            delay(120)
                            focusPage()
                            placed[0] = true
                        }
                        LaunchedEffect(pageStart.value) {
                            if (pageStart.value != null && placed[0] && !railOpen) {
                                delay(120)
                                if (placed[0]) focusPage()
                            }
                        }
                        DisposableEffect(view) {
                            val listener = ViewTreeObserver.OnTouchModeChangeListener { touch ->
                                if (touch) firstPress.touch(android.os.SystemClock.uptimeMillis())
                                if (ownLeave[0]) return@OnTouchModeChangeListener
                                // A D-pad key left touch mode before the activity saw it: the first press after a touch.
                                if (!touch && firstPress.leftTouch(android.os.SystemClock.uptimeMillis())) {
                                    // At once, not when the placing below runs: leaving touch mode can hand the page a
                                    // focus first, and nothing may scroll for it.
                                    controls.top.cancel()
                                    com.brumeh.pockethinge.ui.quietPlace = true
                                    val kept = keptNow()
                                    val keepAt = controls.keep
                                    view.post { placeAfterTouch(kept, keepAt) }
                                    return@OnTouchModeChangeListener
                                }
                                // Compose's own first focus may have taken the top bar already: the page's start wins.
                                // Again a frame later: on Android 12 the first request can come before the window has focus.
                                if (!touch && !railOpen) {
                                    focusPage()
                                    placed[0] = true
                                    // Only while no key moved it on since (one may have left touch mode). Leaving it at start
                                    // (requestFocusFromTouch) also enters the view from a direction, which moved focus off the start.
                                    view.post { if (placed[0] || !pageHasFocus[0]) focusPage() }
                                }
                            }
                            val windowFocus = ViewTreeObserver.OnWindowFocusChangeListener { focused ->
                                if (focused && !view.isInTouchMode && !railOpen && !pageHasFocus[0]) view.post { focusPage() }
                            }
                            view.viewTreeObserver.addOnTouchModeChangeListener(listener)
                            view.viewTreeObserver.addOnWindowFocusChangeListener(windowFocus)
                            onDispose {
                                view.viewTreeObserver.removeOnTouchModeChangeListener(listener)
                                view.viewTreeObserver.removeOnWindowFocusChangeListener(windowFocus)
                            }
                        }
                        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                            Row(Modifier.fillMaxSize()) {
                                Spacer(Modifier.width(RAIL_WIDTH))
                                Column(Modifier.weight(1f)) {
                                    Box(
                                        Modifier.weight(1f).focusRequester(page).onFocusChanged {
                                            pageHasFocus[0] = it.hasFocus
                                            if (com.brumeh.pockethinge.ui.refocusWatch.pageFocus(it.hasFocus)) com.brumeh.pockethinge.ui.armClickGuard()
                                        }
                                            .onGloballyPositioned { pageCoords[0] = it }
                                            .onPreviewKeyEvent { placed[0] = false; controls.top.cancel(); controls.keys++; false }
                                            .onFocusedBoundsChanged { focusedInPage[0] = it }
                                            // Only when no control used the key (a text field's cursor, a slider).
                                            .onKeyEvent { e ->
                                                // Right moves along its row or into the pane beside it; with nothing there it does nothing.
                                                if (e.key == Key.DirectionRight) {
                                                    if (e.type == KeyEventType.KeyDown) focusedInPage[0]?.takeIf { it.isAttached }?.boundsInWindow()?.let { controls.focusRightOnRow(it) }
                                                    return@onKeyEvent true
                                                }
                                                if (e.key != Key.DirectionLeft || e.type != KeyEventType.KeyDown) return@onKeyEvent false
                                                val from = focusedInPage[0]?.takeIf { it.isAttached }?.boundsInRoot() ?: return@onKeyEvent false
                                                focusManager.moveFocus(FocusDirection.Left)
                                                // Compose weighs distance and can pick a control far off: see leftGoesToRail.
                                                val to = focusedInPage[0]?.takeIf { it.isAttached }?.boundsInRoot()
                                                val shown = pageCoords[0]?.takeIf { it.isAttached }?.boundsInRoot()
                                                // On the pane itself (no control on the page) Left opens the rail.
                                                if (to != null && shown != null && (leftGoesToRail(from, to, shown) || (to == from && controls.paneStop.value))) {
                                                    railAsked[0] = true
                                                    runCatching { railItems.getValue(screen).requestFocus() }
                                                    railAsked[0] = false
                                                }
                                                true
                                            }
                                            .focusGroup(),
                                    ) { CompositionLocalProvider(LocalPageStart provides pageStart, LocalRailShown provides true, LocalPageControls provides controls, content = content) }
                                    HintBar(
                                        com.brumeh.pockethinge.ui.hintOverride.value ?: when {
                                            com.brumeh.pockethinge.ui.roundHold.value -> stringResource(R.string.hint_bar_stop)
                                            openConfirms.intValue > 0 -> stringResource(R.string.hint_bar_confirm)
                                            backLabel != null -> stringResource(R.string.hint_bar_page, backLabel.orEmpty())
                                            else -> stringResource(R.string.hint_bar)
                                        },
                                    )
                                }
                            }
                            // The open rail draws over the page, which never reflows; the scrim says so.
                            if (railOpen) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)))
                            SideRail(
                                screen,
                                expanded = railOpen,
                                onSelect = { screen = it },
                                page = page,
                                requesters = railItems,
                                asked = { railAsked[0] },
                                enterPage = { focusPage() },
                                modifier = Modifier.zIndex(1f).onFocusChanged { railOpen = it.hasFocus },
                            )
                        }
                    } else {
                        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                            Box(Modifier.weight(1f)) { content() }
                            HintBar(
                                when {
                                    com.brumeh.pockethinge.ui.roundHold.value -> stringResource(R.string.hint_bar_stop)
                                    openConfirms.intValue > 0 -> stringResource(R.string.hint_bar_confirm)
                                    screen == Screen.SETUP -> stringResource(R.string.hint_bar_setup)
                                    backLabel != null -> stringResource(R.string.hint_bar_page, backLabel.orEmpty())
                                    else -> stringResource(R.string.hint_bar)
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN) firstPress.touch(ev.eventTime)
        return super.dispatchTouchEvent(ev)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // During a recorder round only the pad's B stops it: the bottom's edge swipe is one of the touches it records.
        if (event.keyCode == KeyEvent.KEYCODE_BACK && com.brumeh.pockethinge.ui.roundHold.value && !com.brumeh.pockethinge.touch.GhostGate.backStops(event.deviceId)) return true
        // A on Stop while a recorder round or a timed touch test runs acts at once.
        if (event.action == KeyEvent.ACTION_DOWN) com.brumeh.pockethinge.ui.refocusWatch.key(event.keyCode)
        val timed = com.brumeh.pockethinge.ui.roundHold.value || (application as PocketHingeApp).touchTests.active.value
        // The first D-pad, A or Start press after a touch only shows the focus; during a round, A on it stops the round.
        // Not the soft keyboard's keys (its Enter after a tap on a text field).
        val show = showFocusAfterTouch
        if (show != null && event.flags and KeyEvent.FLAG_SOFT_KEYBOARD == 0) {
            when (firstPress.key(event.keyCode, event.downTime, event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0, timed)) {
                FirstPress.Do.SHOW -> { show(); return true }
                FirstPress.Do.STOP -> { runningStop.value?.stop?.invoke() ?: show(); return true }
                FirstPress.Do.DROP -> return true
                FirstPress.Do.PASS -> Unit
            }
        }
        // Left unhandled, Start falls back to DPAD_CENTER (Generic.kcm) and clicks the focused control: it does nothing here.
        if (event.keyCode == KeyEvent.KEYCODE_BUTTON_START) return true
        if (!timed && com.brumeh.pockethinge.ui.clickGuard.drops(event.keyCode, event.downTime)) return true
        val step = when (event.keyCode) {
            KeyEvent.KEYCODE_BUTTON_L1 -> -1
            KeyEvent.KEYCODE_BUTTON_R1 -> 1
            else -> return super.dispatchKeyEvent(event)
        }
        val walk = sectionStep ?: return super.dispatchKeyEvent(event)
        if (com.brumeh.pockethinge.ui.roundHold.value) return true
        // A page that pages its text with them takes them here: after a touch nothing on it has the focus to get a key.
        com.brumeh.pockethinge.ui.pageStep?.let { if (event.action == KeyEvent.ACTION_DOWN) it(step); return true }
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) walk(step)
        return true
    }

    // Immersive, like the games around it: the 480 dp height is the scarce side on these screens,
    // and the status bar would flash each time focus moves between a game and this app.
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) WindowCompat.getInsetsController(window, window.decorView).run {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        // The first focus waits for the window to leave touch mode, where nothing takes focus. Some firmware
        // stays in touch mode whatever its D-pad does, so Welcome and every page opened with nothing
        // focused: leave it once at start; a later tap goes back to touch as usual.
        if (hasFocus && !leftTouchAtStart) {
            leftTouchAtStart = true
            if (window.decorView.isInTouchMode) findViewById<ViewGroup>(android.R.id.content).getChildAt(0)?.requestFocusFromTouch()
        }
    }

    private var leftTouchAtStart = false

    companion object {
        private const val KEY_ONBOARDED = "onboarded"

        /** Extra naming the [Screen] to open. */
        const val EXTRA_SECTION = "com.brumeh.pockethinge.SECTION"

        fun sectionOf(intent: android.content.Intent?): Screen? =
            intent?.getStringExtra(EXTRA_SECTION)?.let { s -> Screen.entries.firstOrNull { it.name == s } }
    }
}

private val RAIL_WIDTH = 64.dp

/** The fade at the pane's foot that says there is more below (moreBelowFade). */
private const val FADE_DP = 32f

/** The rail's sections, their names and icons. */
private val SECTIONS = listOf(
    Triple(Screen.HOME, R.string.nav_home, Icons.Rounded.Home),
    Triple(Screen.INPUT, R.string.nav_input, Icons.Rounded.SportsEsports),
    Triple(Screen.SCREENS, R.string.nav_screens, Icons.Rounded.Monitor),
    Triple(Screen.APPS, R.string.nav_apps, Icons.Rounded.Apps),
    Triple(Screen.GUIDES, R.string.nav_guides, Icons.AutoMirrored.Rounded.MenuBook),
    Triple(Screen.TOUCH, R.string.nav_touch, Icons.Rounded.TouchApp),
    Triple(Screen.PANEL, R.string.nav_panel, Icons.Rounded.Dashboard),
    Triple(Screen.SETTINGS, R.string.nav_settings, Icons.Rounded.Settings),
)

/**
 * Landscape screens: a 64 dp icon rail. While it has focus it widens
 * over the page with the section names. Focus entering it lands on the open section; A opens a
 * section and sends focus into its page, which closes the rail.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun SideRail(
    current: Screen,
    expanded: Boolean,
    onSelect: (Screen) -> Unit,
    page: FocusRequester,
    requesters: Map<Screen, FocusRequester>,
    asked: () -> Boolean,
    enterPage: () -> Unit,
    modifier: Modifier,
) {
    val inputMode = LocalInputModeManager.current
    var chosen by remember { mutableStateOf(false) }
    val width by animateDpAsState(if (expanded) 204.dp * LocalDensity.current.fontScale.coerceAtLeast(1f) else RAIL_WIDTH, tween(if (expanded) 160 else 120), label = "rail")
    LaunchedEffect(current) {
        // Once the picked section is laid out, focus moves into it (D-pad only).
        if (chosen) {
            chosen = false
            withFrameNanos { }
            // Straight to the page's start: a move Right found the nearest control, or none.
            if (inputMode.inputMode == InputMode.Keyboard) enterPage()
        }
    }
    Column(
        modifier
            .fillMaxHeight()
            .width(width)
            .background(if (expanded) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.surfaceContainerLow)
            // Only a D-pad Left enters the rail, onto the open section. Any other way in (the
            // window's first focus search when nothing is focused) goes to the page instead, so the
            // rail does not open by itself; cancelling here would stop that search altogether.
            // A request for a rail item runs this with Enter too (seen on the DS): when the page asked for the
            // rail itself, it lands on the open section instead of bouncing back to the page.
            .focusProperties { enter = { dir -> if (dir == FocusDirection.Left || asked()) requesters.getValue(current) else page } }
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        SECTIONS.forEach { (target, label, icon) ->
            val on = target == current
            // Every section opens; one without the access it needs says why inside.
            val tint = if (on) MaterialTheme.colorScheme.background else MaterialTheme.colorScheme.onSurfaceVariant
            Row(
                Modifier
                    .focusRing(12, inset = true)
                    .focusRequester(requesters.getValue(target))
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (on) MaterialTheme.colorScheme.onSurface else Color.Transparent)
                    // The ring alone marks focus: an accent fill under the accent ring hides it.
                    .selectable(on, remember { MutableInteractionSource() }, null, role = Role.Tab) {
                        // From this A on: a new page can take longer to compose than a quick second A takes to come.
                        if (inputMode.inputMode == InputMode.Keyboard) com.brumeh.pockethinge.ui.armClickGuard()
                        // The open section does not change, so nothing would reset [chosen]: move now.
                        if (on) enterPage() else {
                            chosen = true
                            onSelect(target)
                        }
                    }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(icon, contentDescription = stringResource(label), tint = tint, modifier = Modifier.size(24.dp))
                if (width > 120.dp) {
                    Spacer(Modifier.width(14.dp))
                    Text(stringResource(label), style = MaterialTheme.typography.labelLarge, color = tint, maxLines = 1)
                }
            }
        }
    }
}

/**
 * Whether a Left move that landed on [to] (from [from], the page shown as [shown], root coordinates)
 * should go into the rail instead. Compose weighs distance, so from a control mid-page it can pick
 * one far off: a button out of view at the page's left edge, or the tile above a button at the same
 * left edge. A move that leaves the row for a control out of view, or
 * for one that is not to the left at all, goes to the rail; a visible control to the left (a list
 * beside a detail pane) is a normal move.
 */
internal fun leftGoesToRail(from: androidx.compose.ui.geometry.Rect, to: androidx.compose.ui.geometry.Rect, shown: androidx.compose.ui.geometry.Rect): Boolean {
    if (to == from) return false
    val leavesRow = to.bottom <= from.top || to.top >= from.bottom
    val offPage = to.bottom <= shown.top || to.top >= shown.bottom
    val notLeft = to.right > from.left
    return leavesRow && (offPage || notLeft)
}

