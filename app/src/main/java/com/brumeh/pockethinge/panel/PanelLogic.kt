package com.brumeh.pockethinge.panel

import com.brumeh.pockethinge.automation.AutomationActivity
import com.brumeh.pockethinge.nuts.NutsLive
import com.brumeh.pockethinge.nuts.NutsProfile
import com.brumeh.pockethinge.nuts.NutsState

/**
 * What the two screens hold, read from two small dumps. The game is the app on top, or the app on the bottom when the
 * top shows only the home screen; the panel takes the other screen.
 */
data class Screensnap(
    /** The app in front on the top screen; null when it is the home launcher. */
    val topApp: String?,
    /** An app that may use the panel's screen is on it or holds it (a dual-screen emulator, one the user lets keep it). */
    val bottomTaken: Boolean,
    /** Any app shows on the bottom: the panel may cover it, but never calls AYANEO's page over it. */
    val bottomApp: Boolean = false,
    /** The game on the bottom screen while the top shows the home screen: the panel goes on top. */
    val bottomGame: String? = null,
    /** Hinge's own page is in front on the top screen ([topApp] is then null). */
    val selfOnTop: Boolean = false,
) {
    /** The app the panel is for, on either screen. */
    val game: String? get() = topApp ?: bottomGame

    /** The screen the panel takes: the one the game leaves free. */
    val panelDisplay: Int get() = if (bottomGame != null) PanelLogic.TOP else PanelLogic.BOTTOM
}

/**
 * The panel's pure parts: when it shows, what the bottom screen holds, the AutoTDP word and its
 * dwell, the alert hold. Checked in tests.
 */
object PanelLogic {
    /** The game's screen and the one the panel takes. */
    const val TOP = 0
    const val BOTTOM = 2

    /** Packages whose windows on the bottom screen are not an app using it. */
    private val OWN_BOTTOM = listOf("com.ayaneo.", "com.android.systemui", "android")

    /**
     * The panel shows when the user turned it on and may draw over apps, an app other than the
     * launcher is in front on top, no app that may keep the bottom is on it, the user did not
     * hide it for this app, and both screens are on.
     */
    fun shows(on: Boolean, overlay: Boolean, snap: Screensnap?, hiddenFor: String?, screenOff: Boolean, keysShowing: Boolean): Boolean =
        on && overlay && snap != null && snap.game != null && !snap.bottomTaken && hiddenFor != snap.game && !screenOff && !keysShowing

    /**
     * From `dumpsys activity activities | grep -E "^Display #|\* Task\{"` and
     * `dumpsys window windows | grep -E "Window #|mDisplayId=|isVisible="`. [self]: Hinge, whose own
     * windows (this panel, the keys) never count as an app on the bottom.
     */
    fun snap(
        tasks: String, windows: String, self: String,
        keeps: (String) -> Boolean = { false }, frontend: (String) -> Boolean = { false },
        keepsAsGame: (String) -> Boolean = keeps,
        /** The pad is locked to the bottom screen, which then keeps the focus with nothing opened there. */
        padOnBottom: Boolean = false,
    ): Screensnap {
        var display = -1
        var top: String? = null
        var topSeen = false
        // Visible apps on the bottom, by package.
        val bottom = mutableListOf<String>()
        // The task's affinity (A=) is not always its package (Settings: com.android.settings.root, RetroHRAI's
        // second screen: com.retrohrai.launcher.secondary): the first activity listed under a task names the app.
        var naming: ((String) -> Unit)? = null
        // Root tasks only (two spaces in): the dump lists every task again, nested, under the last display.
        val task = Regex("""^  \* Task\{\w+ #\d+ type=(\w+)(?: A=\d+:([\w.]+))? .*?visible=(true|false)(?: .*?mode=(\w+))?""")
        // A game in picture-in-picture over the top: the full-screen app under it is the game, or it is with only home there.
        var pip: String? = null
        val activity = Regex("""\* Hist\s+#\d+: ActivityRecord\{\w+ u\d+ ([\w.]+)/""")
        tasks.lineSequence().forEach { line ->
            Regex("""^Display #(\d+)""").find(line.trim())?.let { display = it.groupValues[1].toInt(); naming = null; return@forEach }
            naming?.let { name ->
                activity.find(line)?.takeIf { it.groupValues[1] !in com.brumeh.pockethinge.apps.Placement.PASSING }?.let {
                    name(it.groupValues[1])
                    naming = null
                    return@forEach
                }
            }
            val m = task.find(line) ?: return@forEach
            val (type, pkg, visible, mode) = m.destructured
            naming = null
            if (display == TOP && !topSeen && mode == "pinned" && type != "home") {
                if (pip == null && pkg.isNotEmpty()) { pip = pkg; naming = { pip = it } }
                return@forEach
            }
            if (display == TOP && !topSeen) {
                topSeen = true
                top = if (type == "home") pip else pkg
                if (type != "home") naming = { top = it }
            }
            if (display == BOTTOM && type != "home" && visible == "true") {
                bottom += pkg
                val i = bottom.lastIndex
                naming = { bottom[i] = it }
            }
        }
        // Nothing but the picture-in-picture task listed on top.
        if (!topSeen) top = pip
        // Hinge's own pages on top are no game, and leave no screen to the panel.
        val hingeOnTop = top == self
        if (hingeOnTop) top = null
        val others = bottom.filter { it != self }
        // With only the home screen on top, an app on the bottom is the game and the panel takes the top.
        val bottomGame = if (top == null && !hingeOnTop) others.firstOrNull() else null
        val game = top ?: bottomGame
        val panelScreen = if (bottomGame != null) TOP else BOTTOM
        // The panel's screen is its own while a game runs, except for an app that may keep it: from either screen (a
        // dual-screen emulator's second window comes later), but a frontend only while it is the game's screen's app,
        // as the game it started takes that screen.
        fun holds(pkg: String) = if (pkg == game) keepsAsGame(pkg) else keeps(pkg) && !frontend(pkg)
        var bottomTaken = game?.let(::holds) == true || (bottomGame == null && others.any(::holds))
        var bottomApp = others.isNotEmpty()
        var name: String? = null
        var onPanelScreen = false
        fun close() {
            val pkg = name?.substringBefore('/')
            if (onPanelScreen && pkg != null && '.' in pkg && pkg != self && OWN_BOTTOM.none { pkg == it || pkg.startsWith(it) }) {
                if (panelScreen == BOTTOM) bottomApp = true
                if (holds(pkg)) bottomTaken = true
            }
        }
        var focused = -1
        windows.lineSequence().forEach { line ->
            Regex("""mTopFocusedDisplayId=(\d+)""").find(line)?.let { focused = it.groupValues[1].toInt(); return@forEach }
            Regex("""Window #\d+ Window\{\w+ u\d+ ([^}]+)\}""").find(line)?.let {
                name = it.groupValues[1].trim()
                onPanelScreen = false
                return@forEach
            }
            if (Regex("""mDisplayId=$panelScreen\b""").containsMatchIn(line)) onPanelScreen = true
            if (line.contains("isVisible=true")) close()
        }
        // A frontend in front on the bottom that took the pad there over the game (a game switcher): it keeps the bottom
        // until the focus is on the top again. Not while the pad is locked to the bottom, which holds the focus there anyway.
        if (panelScreen == BOTTOM && game != null && focused == BOTTOM && !padOnBottom && others.firstOrNull()?.let(frontend) == true) bottomTaken = true
        return Screensnap(top, bottomTaken, bottomApp, bottomGame, hingeOnTop)
    }

    /** The command that prints both dumps, small: filtered on the device. */
    const val SNAP_COMMAND =
        "dumpsys activity activities | grep -E '^Display #|\\* Task\\{|\\* Hist'; echo '--windows--'; " +
            "dumpsys window windows | grep -E 'Window #|mDisplayId=|isVisible=|mTopFocusedDisplayId='"

    const val SPLIT = "--windows--"

    /** Nuts' AutoTDP word, in Nuts' own terms; [limit] wins, as in Nuts' overlay. */
    enum class Word { HOLDING, CUT, RAISED, REVERTED, WAITING, OFF, LIMIT_SYSTEM, LIMIT_REACH }

    fun word(live: NutsLive): Word = when {
        live.limit == "system" -> Word.LIMIT_SYSTEM
        live.limit == "reach" -> Word.LIMIT_REACH
        !live.autoOn -> Word.OFF
        else -> when (live.action) {
            "holding" -> Word.HOLDING
            "cut" -> Word.CUT
            "raised" -> Word.RAISED
            "reverted" -> Word.REVERTED
            else -> Word.WAITING // the first cycle has no action yet
        }
    }

    /** A cut, raise or undo stays at least this long, so a cut then a hold is not a 2 s flash. */
    const val DWELL_MS = 4_000L

    /** What to show now: the new word, unless the one on screen is an event that has not stayed [DWELL_MS]. */
    fun dwell(shown: Word?, shownAt: Long, next: Word, now: Long): Pair<Word, Long> {
        if (shown == null || shown == next) return next to (if (shown == next) shownAt else now)
        val event = shown == Word.CUT || shown == Word.RAISED || shown == Word.REVERTED
        return if (event && now - shownAt < DWELL_MS) shown to shownAt else next to now
    }

    /** An alert turns on once its condition has held 5 s and off 5 s after it ends. */
    const val ALERT_HOLD_MS = 5_000L

    /** [since]: when the condition last changed; returns (on, since) for the next call. */
    fun alert(on: Boolean, condition: Boolean, since: Long, now: Long): Pair<Boolean, Long> = when {
        condition == on -> on to now
        now - since >= ALERT_HOLD_MS -> condition to now
        else -> on to since
    }

    /** Battery and heat thresholds when Nuts gives none. */
    const val BATTERY_LOW = 15
    const val CPU_HOT = 85.0

    /** The Nuts line under the FPS when there is no AutoTDP word. */
    enum class NutsLine { NONE, MISSING, UPDATE, IDLE }

    fun nutsLine(state: NutsState): NutsLine = when (state) {
        NutsState.NotInstalled -> NutsLine.MISSING
        NutsState.NoAccess -> NutsLine.UPDATE
        is NutsState.Idle -> NutsLine.IDLE
        else -> NutsLine.NONE
    }

    /** Minutes as "1 h 05" or "42 min". */
    fun timeLeft(minutes: Long?): String? = minutes?.takeIf { it >= 0 }?.let { if (it >= 60) "%d h %02d".format(it / 60, it % 60) else "$it min" }

    /** Half the user's bottom level, never below 8 of 255; null when it is already that low. */
    fun dimLevel(user: Int): Int? = (user / 2).coerceAtLeast(8).takeIf { it < user }

    fun backlight(level: Int, top: Boolean = false) = "echo $level > /sys/class/backlight/panel${if (top) 0 else 1}-backlight/brightness"

    /** SurfaceFlinger's page-flip count: how many frames the screens have shown. */
    const val FLIPS_COMMAND = "service call SurfaceFlinger 1013"

    /** The count from `Result: Parcel(00001234   '4...')`; null when the call failed. */
    fun flips(output: String): Long? = Regex("""Parcel\(\s*([0-9a-fA-F]{8})""").find(output)?.groupValues?.get(1)?.toLongOrNull(16)

    /** Frames per second over [ms]; null for a gap too short or long to mean anything, or a wrapped count. */
    fun fps(frames: Long, ms: Long): Int? = if (frames < 0 || ms !in 500..10_000) null else Math.round(frames * 1000.0 / ms).toInt()

    const val NO_FPS = "–"

    /** Nuts samples in a row without an FPS that show [NO_FPS]; one is normal in play (a new surface, a cycle with no frame). */
    const val FPS_GONE_AFTER = 2

    /** Nuts' FPS for [game]: the [last] number and how many samples in a row since had none; [ts] tells samples apart. */
    data class FpsRun(val game: String?, val ts: Long?, val empty: Int, val last: String) {
        val shown get() = if (empty >= FPS_GONE_AFTER) NO_FPS else last
    }

    /**
     * The run after one read of Nuts' `/live` ([live] null: not connected). A read with the same `ts` is the
     * same sample; a sample with an FPS, another game or a disconnect starts over, and a new game never
     * shows the old game's number. While the panel's game [top] is on screen, a sample that names another app
     * (Nuts' first one after a switch still names the game before) shows [NO_FPS]: the panel's title follows [top].
     * A PC game inside [top] (`top/file.exe`) is [top]'s; with no game on top (home over a picture-in-picture game)
     * Nuts' game is the one to show.
     */
    fun fpsRun(prev: FpsRun?, live: com.brumeh.pockethinge.nuts.NutsLive?, top: String?): FpsRun? = when {
        live == null -> null
        top != null && live.game != null && live.game != top && !live.game.startsWith("$top/") ->
            FpsRun(live.game, live.ts, FPS_GONE_AFTER, NO_FPS)
        live.fps != null -> FpsRun(live.game, live.ts, 0, "%d".format(live.fps.toInt()))
        prev == null || prev.game != live.game -> FpsRun(live.game, live.ts, 1, NO_FPS)
        live.ts != null && live.ts == prev.ts -> prev
        else -> prev.copy(ts = live.ts, empty = prev.empty + 1)
    }

    /** The panel's FPS: Nuts' while connected, [NO_FPS] right after a disconnect until [own] (Hinge's count) reads again. */
    fun shownFps(prev: FpsRun?, run: FpsRun?, own: String): String = run?.shown ?: if (prev != null) NO_FPS else own

    /**
     * The game the Guide tab shows for [top]: the user's pick while that app stays on top, else the
     * game found inside it (an emulator), else the app itself.
     */
    fun guideKey(top: String?, found: com.brumeh.pockethinge.companion.EmuGame?, picked: Pair<String, String>?): String? = when {
        top == null -> null
        picked != null && picked.first == top -> picked.second
        found != null && found.pkg == top -> found.key
        else -> com.brumeh.pockethinge.companion.Companion.APP + top
    }

    /** Touch goes back to Glance after the user's quiet time; Performance waits at least 30 s (its rows take a while to read). */
    fun quietMs(tab: PanelTab, quietAfterS: Int): Long = (if (tab == PanelTab.PERFORMANCE) maxOf(quietAfterS, PERF_QUIET_S) else quietAfterS) * 1_000L

    const val PERF_QUIET_S = 30

    /** The Nuts profile that applies to [top]: its own, else the default (key ""). */
    fun profileFor(profiles: List<NutsProfile>, top: String?): NutsProfile? =
        profiles.firstOrNull { top != null && it.key == top } ?: profiles.firstOrNull { it.key == "" }

    /** The Nuts profile key the panel writes to and reads, and the key to remember for the game (null: none). */
    data class NutsKey(val key: String, val remember: String?)

    /**
     * The profile key for [game] (the panel's app, a package). A PC game inside it has its own key, `package/file.exe`,
     * which Nuts finds only while that app has focus, so the key seen last is [remembered] while the same app stays on
     * the panel. A [live] row counts only when fresh, and its keys only when they belong to [game]: Nuts takes the
     * focused app's profile, which can be the other screen's app. Null without a game: nothing is sent.
     */
    fun nutsKey(game: String?, live: NutsLive?, remembered: String?): NutsKey? {
        if (game == null) return null
        fun of(k: String?) = k != null && (k == game || k.startsWith("$game/"))
        val fresh = live?.takeIf { it.measuring }
        val profile = fresh?.profile?.takeIf(::of)
        val pc = fresh?.game?.takeIf { it.startsWith("$game/") }
        return when {
            pc != null -> (profile ?: pc).let { NutsKey(it, it) }
            remembered != null && of(remembered) -> NutsKey(remembered, remembered)
            profile != null -> NutsKey(profile, null)
            else -> NutsKey(game, null)
        }
    }

    /** The panel left because the top went home and no app shows on the bottom: AYANEO's page must come back. */
    fun freesBottom(snap: Screensnap?, keysShowing: Boolean): Boolean = bottomFree(snap, keysShowing) && !snap!!.selfOnTop

    /**
     * As [freesBottom], but Hinge's own page is on top: AYANEO's page would take the pad from it, so the call is owed
     * until the top goes home.
     */
    fun owesBottom(snap: Screensnap?, keysShowing: Boolean, awake: Boolean): Boolean =
        // A reading that failed with the screens on says nothing: the call stays owed for the next one.
        if (snap == null) awake else bottomFree(snap, keysShowing) && snap.selfOnTop

    private fun bottomFree(snap: Screensnap?, keysShowing: Boolean) =
        snap != null && snap.game == null && !snap.bottomTaken && !snap.bottomApp && !keysShowing

    /** What to do about AYANEO's page after a reading with the panel off the bottom. */
    enum class Free { NONE, OWE, WAIT, SEND }

    /**
     * A reading is about 0.1 s old when it is acted on, and an app started in that moment (a frontend opened as a game
     * closes) would lose the focus to AYANEO's page: the page is called only when [frees] ([freesBottom]) held from
     * the reading the call became [owed] ([leftAt] still null) through readings at least [FREE_WAIT_MS] later; a
     * reading sooner (the loop was poked) keeps waiting, and any reading where it fails drops the call. The call is
     * [owed] from the reading the panel left in, and stays owed without a wait while [owes] ([owesBottom]) holds, so the
     * wait starts when the top goes home from Hinge's page (or from a reading that failed).
     */
    fun free(leftAt: Long?, owed: Boolean, frees: Boolean, owes: Boolean, now: Long): Free = when {
        frees && leftAt != null -> if (now - leftAt >= FREE_WAIT_MS) Free.SEND else Free.WAIT
        frees && owed -> Free.WAIT
        owes && (owed || leftAt != null) -> Free.OWE
        else -> Free.NONE
    }

    // AYANEO's bottom launcher takes the focus from an app started up to about 0.5 s before its home intent (measured).
    const val FREE_WAIT_MS = 1_000L

    /** AYANEO's bottom launcher, its home intent delivered again (no chooser: limited to its package). */
    const val FREE_BOTTOM_COMMAND =
        "am start --display 2 -a android.intent.action.MAIN -c android.intent.category.SECONDARY_HOME -p com.ayaneo.home"

    /**
     * The page's start moves the focused display, and the gamepad with it, to the bottom; Hinge's invisible
     * [AutomationActivity] started on the top, with no action, moves it back and finishes at once, leaving in front
     * whatever was there. Not a touch: until the first real touch after a restart the input dispatcher gives an
     * injected touch no usable source, its DOWN waits for a focused window and the home app stops responding. Not a
     * home intent: a frontend set as home answers it by going back to its first page or opening its page again.
     * [pkg]: Hinge's package (the debug build has its own); the class keeps its name in both.
     */
    fun focusTop(pkg: String) = "am start --display 0 -n $pkg/${AutomationActivity::class.java.name}"

    /**
     * Whether [focusTop] may go: from the input dispatcher's current state (the dump's first section; a second
     * one is its state at the last ANR), the focused display is the bottom, no controller lock holds the pad (the lock
     * keeps it where it is), and no finger is down on the top, which gives the pad back by itself. Anything else, a dump
     * it can't read included: nothing is sent. The
     * focused display is set inside the activity start, so it has moved by the time `am start` returns.
     */
    const val FOCUS_ON_BOTTOM =
        "s=\$(dumpsys input | sed -n '/^Input Dispatcher State:/,/^  Display: /p'); " +
            "echo \"\$s\" | grep -qx '  FocusedDisplayId: 2' && echo \"\$s\" | grep -qx '  LockedGamepadDisplayId: -1' && " +
            "{ echo \"\$s\" | grep -qx '  TouchStates: <no displays touched>' || { echo \"\$s\" | grep -qx '  TouchStatesByDisplay:' && " +
            "echo \"\$s\" | grep -qE '^    -?[0-9]+: ' && ! echo \"\$s\" | grep -qE '^    0: '; }; }"

    /** A shell function `h`: the top screen's front task is the home screen. */
    const val HOME_ON_TOP =
        "h() { dumpsys activity activities | grep -E '^Display #|^  \\* Task\\{' | grep -A1 '^Display #0' | grep -q 'type=home'; }"

    /**
     * [FREE_BOTTOM_COMMAND] only while the top screen's front task is still the home screen, checked in the same shell
     * so nothing started since the last reading (Hinge's own page included) gets covered; then, only if the call went
     * out, [FOCUS_ON_BOTTOM] holds and the home screen is still on top, checked again last, [focusTop]: only
     * after Hinge's own call, never on its own.
     */
    fun freeBottomIfHome(pkg: String) =
        "$HOME_ON_TOP; h && $FREE_BOTTOM_COMMAND && { $FOCUS_ON_BOTTOM; } && h && ${focusTop(pkg)}"

    /** The panel's window is made again when the type it needs changed or the helper it was made with is gone. */
    fun newWindow(type: Int, wanted: Int, sameHelper: Boolean): Boolean = type != wanted || !sameHelper

    /** Nuts' answer to an overlay it may not draw. */
    const val OVERLAY_NOT_ALLOWED = "overlay_not_allowed"

    /** After a set of [key]: an overlay refused for the permission shows the hint; an overlay set that worked clears it. */
    fun overlayBlocked(was: Boolean, key: String, reply: com.brumeh.pockethinge.nuts.NutsClient.Reply): Boolean =
        if (key != "overlay") was else !reply.ok && reply.error == OVERLAY_NOT_ALLOWED

    /** Turning the panel on with the helper off asks for the helper too; turning it off never touches the helper. */
    fun askHelper(turningOn: Boolean, helperOn: Boolean): Boolean = turningOn && !helperOn
}
