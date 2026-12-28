package com.brumeh.pockethinge.screens

import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.junit4.ComposeTestRule
import com.brumeh.pockethinge.MainActivity
import com.brumeh.pockethinge.shell.ProcessShell
import com.brumeh.pockethinge.shell.ShellResult
import com.brumeh.pockethinge.shell.XsuShell
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import java.io.File
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.time.Duration

/** The Pocket DS's screens, in dp at their own densities (1920x1080 at 360 dpi, 1024x768 at 227 dpi). */
enum class Screen(val w: Int, val h: Int, val dpi: Int) {
    TOP(853, 480, 360),
    BOTTOM(722, 541, 227),
}

/** The root shell of the device, without a device: remembers every command and answers what [answers] says. */
@Implements(ProcessShell::class)
class FakeShell {
    @RealObject lateinit var real: ProcessShell

    @Implementation suspend fun isReady(): Boolean = on && real is XsuShell

    @Implementation suspend fun exec(command: String, timeoutMs: Long): ShellResult {
        commands += command
        val out = answers.entries.firstOrNull { it.key in command }?.value ?: if (command.trim() == "id -u") "0" else ""
        return ShellResult(0, out)
    }

    companion object {
        var on = true
        /** The output of a command that contains the key; anything else answers nothing. */
        val answers = LinkedHashMap<String, String>()
        val commands: MutableList<String> = java.util.concurrent.CopyOnWriteArrayList()
    }
}

/**
 * Robolectric takes a window that starts keeping the screen on for one being resized, and draws it from a thread that
 * never ends while the test holds the frames: the reset after the test waited for it without end. Here it ends at once.
 */
@Implements(className = "com.android.internal.policy.BackdropFrameRenderer", isInAndroidSdk = false)
class NoResizeFrame {
    @Implementation fun run() = Unit
}

/** One control on screen. [whole]: nothing cuts it, neither its card, the pane's edge nor a squeezed layout. */
class Spot(
    val label: String, val clickable: Boolean, val enabled: Boolean, val focused: Boolean, val rail: Boolean,
    val whole: Boolean, val shown: Rect, val full: Rect, val selected: Boolean?,
) {
    override fun toString() = "$label [shown $shown of $full]"
}

/** Clocks, frames and what is on screen, for any of the app's windows. */
abstract class Device(protected val rule: ComposeTestRule) : AutoCloseable {
    protected val app get() = RuntimeEnvironment.getApplication()

    init {
        // No test reaches the network: every connection goes to a closed local port, but for other tests' own local servers.
        ProxySelector.setDefault(object : ProxySelector() {
            override fun select(uri: URI) = listOf(if (uri.host == "127.0.0.1") Proxy.NO_PROXY else Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", 1)))
            override fun connectFailed(uri: URI, sa: SocketAddress, e: java.io.IOException) = Unit
        })
        FakeShell.commands.clear()
        // The app keeps a few states in statics, which outlive one test's application.
        resetStatics()
        rule.mainClock.autoAdvance = false
        // androidx keeps the first application it saw in a static: the next test's view models would live in the last test's app.
        org.robolectric.util.ReflectionHelpers.setStaticField(androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory::class.java, "_instance", null)
    }

    /** By name, as each field may be missing from an older build of the app. */
    private fun resetStatics() {
        fun static(file: String, name: String): Any? = runCatching {
            Class.forName("com.brumeh.pockethinge.ui.$file").getDeclaredMethod("get" + name.replaceFirstChar(Char::uppercase)).invoke(null)
        }.getOrNull()
        fun field(o: Any?, name: String, value: Any) { if (o != null) runCatching { org.robolectric.util.ReflectionHelpers.setField(o, name, value) } }
        field(static("ClickGuardKt", "clickGuard"), "armedAt", Long.MIN_VALUE / 2)
        static("ClickGuardKt", "firstPress").let { field(it, "touched", false); field(it, "from", Long.MIN_VALUE / 2); field(it, "to", Long.MIN_VALUE / 2) }
        (static("ControlsKt", "openConfirms") as? androidx.compose.runtime.MutableIntState)?.intValue = 0
        @Suppress("UNCHECKED_CAST")
        (static("ControlsKt", "roundHold") as? androidx.compose.runtime.MutableState<Boolean>)?.value = false
        @Suppress("UNCHECKED_CAST")
        (static("ClickGuardKt", "runningStop") as? androidx.compose.runtime.MutableState<Any?>)?.value = null
        runCatching { Class.forName("com.brumeh.pockethinge.ui.FocusRingKt").getDeclaredMethod("setQuietPlace", Boolean::class.javaPrimitiveType).invoke(null, false) }
    }

    fun text(name: String): String = app.getString(app.resources.getIdentifier(name, "string", app.packageName).also { check(it != 0) { "no string $name" } })

    /** Ends what the app runs in the background: past the test, it would find Android gone and fail the next one. */
    protected fun endBackground() {
        val job = org.robolectric.util.ReflectionHelpers.getField<kotlinx.coroutines.CoroutineScope>(app, "scope").coroutineContext[kotlinx.coroutines.Job]!!
        job.cancel()
        val end = System.nanoTime() + 5_000_000_000
        while (!job.isCompleted && System.nanoTime() < end) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(1) }
    }

    // --- time ---

    fun frame() {
        rule.mainClock.advanceTimeByFrame()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(FRAME))
        layOut()
    }

    /** Lays out what changed outside a frame (a scroll without animation), as the next draw does on a device: here nothing draws. */
    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
    private fun layOut() {
        fun under(v: android.view.View) {
            if (v is androidx.compose.ui.platform.ViewRootForTest) v.measureAndLayoutForTest()
            else if (v is android.view.ViewGroup) for (i in 0 until v.childCount) under(v.getChildAt(i))
        }
        windows().filter { it.isAttachedToWindow }.forEach(::under)
    }

    fun frames(ms: Long) = repeat(((ms + FRAME - 1) / FRAME).toInt()) { frame() }

    /** Until the screen has looked the same for [quiet] frames, give or take [STILL] px. Work on other threads gets a little real time each frame. */
    fun settle(quiet: Int = 10) {
        var same = 0
        var last = emptyList<Spot>()
        repeat(400) {
            frame()
            Thread.sleep(1)
            val now = spots()
            if (still(last, now)) same++ else { same = 0; last = now }
            if (same >= quiet) return
        }
        error("the screen never settles: $last")
    }

    protected fun still(a: List<Spot>, b: List<Spot>) = a.size == b.size && a.indices.all { i ->
        a[i].label == b[i].label && a[i].focused == b[i].focused && a[i].enabled == b[i].enabled && a[i].selected == b[i].selected &&
            kotlin.math.abs(a[i].shown.top - b[i].shown.top) <= STILL && kotlin.math.abs(a[i].shown.left - b[i].shown.left) <= STILL &&
            kotlin.math.abs(a[i].shown.bottom - b[i].shown.bottom) <= STILL
    }

    fun until(what: String, done: () -> Boolean) {
        val end = System.nanoTime() + 10_000_000_000
        while (!done()) {
            check(System.nanoTime() < end) { "never: $what. On screen: ${spots()}" }
            frame()
            Thread.sleep(2)
        }
    }

    /** Every settled step and what it left, for a failure's message. */
    val path = mutableListOf<String>()

    // --- what is on screen ---

    /** The views whose trees count: every window, or only the one a subclass looks at. */
    protected open fun windows(): List<android.view.View> = android.view.inspector.WindowInspector.getGlobalWindowViews()

    /** Every window's tree as it is now. The rule's own finders wait for idle first, which moves the clock between two presses. */
    protected fun roots(merged: Boolean = true): List<SemanticsNode> {
        fun under(v: android.view.View): List<SemanticsNode> = when (v) {
            // Merged: a control with the words inside it, as a person reads it. Unmerged: each text with its own layout.
            is androidx.compose.ui.platform.ViewRootForTest -> listOf(if (merged) v.semanticsOwner.rootSemanticsNode else v.semanticsOwner.unmergedRootSemanticsNode)
            is android.view.ViewGroup -> (0 until v.childCount).flatMap { under(v.getChildAt(it)) }
            else -> emptyList()
        }
        return windows().filter { it.isAttachedToWindow }.flatMap(::under)
    }

    /** Left of this (dp) is the section rail. */
    protected open val railDp = 0

    /**
     * Every control and focus stop in the tree now, in reading order, named by what it says: its own text, its
     * description, or the text inside it. A control below the pane's edge is there too, but not whole.
     */
    fun spots(): List<Spot> {
        val out = mutableListOf<Spot>()
        for (root in roots()) {
            val px = root.layoutInfo.density.density
            // A control inside another one (a text field inside its pad ring) is part of it, as a person sees it.
            fun visit(n: SemanticsNode, inside: Boolean = false) {
                val c = n.config
                val clickable = c.getOrNull(SemanticsActions.OnClick) != null
                val control = clickable || c.getOrNull(SemanticsProperties.Focused) != null
                if (control && (!inside || c.getOrNull(SemanticsProperties.Focused) == true)) {
                    val shown = n.boundsInRoot
                    // From its centre: the focus ring's growth moves the corner.
                    val half = Offset(n.size.width / 2f, n.size.height / 2f)
                    val centre = n.layoutInfo.coordinates.localToRoot(half)
                    val full = Rect(centre - half, centre + half)
                    val whole = shown.width >= full.width - 1 && shown.height >= full.height - 1
                    val selected = c.getOrNull(SemanticsProperties.Selected) ?: c.getOrNull(SemanticsProperties.ToggleableState)?.let { it == ToggleableState.On }
                    out += Spot(words(n), clickable, c.getOrNull(SemanticsProperties.Disabled) == null, c.getOrNull(SemanticsProperties.Focused) == true,
                        n.positionInRoot.x < railDp * px, whole, shown, full, selected)
                }
                n.children.forEach { visit(it, inside || clickable) }
            }
            visit(root)
        }
        // Controls that say the same (a Start in each card) are told apart by their order on the page, which scrolling keeps.
        val count = HashMap<String, Int>()
        return out.map { s ->
            val n = count.merge(s.label, 1, Int::plus)!!
            if (n == 1) s else Spot("${s.label} ($n)", s.clickable, s.enabled, s.focused, s.rail, s.whole, s.shown, s.full, s.selected)
        }
    }

    /** What a control says: its own words, else the words of what it holds. */
    protected fun words(n: SemanticsNode): String {
        fun own(n: SemanticsNode) = (n.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }
            ?: n.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ")).orEmpty()
        fun all(n: SemanticsNode): List<String> = listOf(own(n)).filter { it.isNotEmpty() } + n.children.flatMap(::all)
        return own(n).ifEmpty { all(n).joinToString(" ") }
    }

    fun page() = spots().filter { !it.rail }

    fun focused() = spots().filter { it.focused }.let { check(it.size <= 1) { "more than one control has the focus: $it" }; it.firstOrNull() }

    /** Every text on screen now, with something of it shown. */
    fun texts(): List<String> {
        fun all(n: SemanticsNode): List<String> =
            (if (n.boundsInRoot.height > 0) n.config.getOrNull(SemanticsProperties.Text)?.map { it.text }.orEmpty() else emptyList()) + n.children.flatMap(::all)
        return roots(merged = false).flatMap(::all).filter { it.isNotBlank() }.distinct()
    }

    fun shows(text: String): Boolean {
        fun has(n: SemanticsNode): Boolean = n.config.getOrNull(SemanticsProperties.Text)?.any { text in it.text } == true || n.children.any(::has)
        return roots().any(::has)
    }

    /** The text node that says exactly [text], with its own layout. */
    fun node(text: String): SemanticsNode {
        fun find(n: SemanticsNode): SemanticsNode? =
            if (n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == text } == true) n else n.children.firstNotNullOfOrNull(::find)
        return roots(merged = false).firstNotNullOfOrNull(::find) ?: error("not on screen: $text")
    }

    /** The place of the text with exactly [text]: what shows of it, and all of it. */
    fun place(text: String): Pair<Rect, Rect> = node(text).let {
        it.boundsInRoot to Rect(it.positionInRoot, androidx.compose.ui.geometry.Size(it.size.width.toFloat(), it.size.height.toFloat()))
    }

    /** Whether [text] is on screen with nothing cut: its box, and each of its lines inside the box (no ellipsis, no clip). */
    fun whole(text: String): Boolean {
        val n = node(text)
        val (shown, full) = place(text)
        if (shown.height < full.height - 1 || shown.width < full.width - 1) return false
        val laid = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(laid)
        val t = laid.firstOrNull() ?: return true
        return fits(t)
    }

    /** All its words are laid out (none past its line limit), its lines fit its box and none ends in an ellipsis or runs past its width. */
    private fun fits(t: androidx.compose.ui.text.TextLayoutResult) =
        !t.multiParagraph.didExceedMaxLines && t.getLineBottom(t.lineCount - 1) <= t.size.height + 1 && (0 until t.lineCount).none { t.isLineEllipsized(it) || t.getLineRight(it) - t.getLineLeft(it) > t.size.width + 1 }

    /** Texts whose box is whole on screen but whose words are not: ellipsized, or clipped by their own box. */
    fun clipped(): List<String> {
        val out = mutableListOf<String>()
        fun visit(n: SemanticsNode) {
            val words = n.config.getOrNull(SemanticsProperties.Text)
            if (words != null && n.boundsInRoot.height > 0 && n.boundsInRoot.height >= n.size.height - 1 && n.boundsInRoot.width >= n.size.width - 1) {
                val laid = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
                n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(laid)
                laid.firstOrNull()?.takeIf { it.lineCount > 0 && !fits(it) }?.let { out += words.joinToString(" ") { w -> w.text } }
            }
            n.children.forEach(::visit)
        }
        roots(merged = false).forEach(::visit)
        return out
    }

    /** The window as a picture, for a failure. */
    abstract fun picture(file: File)

    companion object {
        /** AYANEO's screen mode setting: both screens on unless an answer says otherwise. */
        const val SCREEN_MODE = "dual_display_mode"
        const val FRAME = 16L
        const val STILL = 2f
    }
}

/**
 * The real app (MainActivity, its view models, its key handling) on the top screen, driven by pad keys only. The
 * app's two clocks, Compose's and Android's, move together one frame at a time, so a press has an exact time.
 */
class Handheld(
    rule: ComposeTestRule, lang: String = "en", scale: Float = 1f, root: Boolean = true, prefs: Map<String, Map<String, Any>> = emptyMap(),
    answers: Map<String, String> = emptyMap(),
) : Device(rule) {
    private val controller: org.robolectric.android.controller.ActivityController<MainActivity>
    val activity: MainActivity get() = controller.get()
    override val railDp = RAIL

    init {
        FakeShell.on = root
        FakeShell.answers.clear()
        FakeShell.answers[SCREEN_MODE] = "1"
        FakeShell.answers.putAll(answers)
        org.robolectric.shadows.ShadowBuild.setManufacturer("AYANEO")
        org.robolectric.shadows.ShadowBuild.setModel("Pocket DS")
        RuntimeEnvironment.setQualifiers("$lang-w${Screen.TOP.w}dp-h${Screen.TOP.h}dp-land-${Screen.TOP.dpi}dpi")
        RuntimeEnvironment.setFontScale(scale)
        app.getSharedPreferences("ui", 0).edit().putBoolean("onboarded", true).commit()
        // As on the DS once Hinge has asked: a screen-off confirm opens in place, not behind Android's dialog.
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        for ((file, values) in prefs) app.getSharedPreferences(file, 0).edit().apply {
            values.forEach { (k, v) -> when (v) { is Boolean -> putBoolean(k, v); is Int -> putInt(k, v); is String -> putString(k, v); else -> error("pref $k") } }
        }.commit()
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        // The DS's own pad: with one, the app leaves touch mode by itself at start.
        val pad = org.robolectric.shadows.ShadowInputDevice.makeInputDeviceNamed("Pad")
        org.robolectric.util.ReflectionHelpers.setField(pad, "mId", PAD)
        org.robolectric.util.ReflectionHelpers.setField(pad, "mSources", InputDevice.SOURCE_GAMEPAD or InputDevice.SOURCE_DPAD)
        shadowOf(app.getSystemService(android.hardware.input.InputManager::class.java)).addInputDevice(pad)
        // The activity asks for its display at start (it must be the top screen).
        System.setProperty("robolectric.createActivityContexts", "true")
        controller = Robolectric.buildActivity(MainActivity::class.java)
        // Left open, the app would keep the next test waiting for it without end.
        try {
            controller.setup().windowFocusChanged(true)
            // Else every frame a view asks for moves Android's clock on its own, away from Compose's.
            org.robolectric.shadows.ShadowChoreographer.setPaused(true)
            org.robolectric.shadows.ShadowChoreographer.setFrameDelay(Duration.ofMillis(FRAME))
            until("the first page has focus") { focused() != null }
            settle()
        } catch (e: Throwable) {
            close()
            throw e
        }
    }

    override fun windows(): List<android.view.View> = listOf(activity.window.decorView)

    override fun close() {
        controller.pause().stop().destroy()
        endBackground()
        shadowOf(Looper.getMainLooper()).idle()
        // State written while closing: left pending, the next test waits for it without end.
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
    }

    // --- keys ---

    private val fallback = HashMap<Int, Long>()

    /** Controls that took a whole click key press, in order. */
    val clicked = mutableListOf<String>()

    /**
     * What Android does with a pad key: the window gets it first; one it leaves unhandled comes back as its key map's
     * fallback (Generic.kcm), with the same down time. A press whose down was handled gets none on its release.
     */
    private fun send(action: Int, code: Int, downAt: Long) {
        val now = SystemClock.uptimeMillis()
        fun event(code: Int, flags: Int) = KeyEvent(downAt, now, action, code, 0, 0, PAD, 0, flags, InputDevice.SOURCE_GAMEPAD or InputDevice.SOURCE_DPAD)
        // As the window's root does before any view sees the key: a D-pad key leaves touch mode, A and B do not.
        if (action == KeyEvent.ACTION_DOWN && code in ARROWS) touchMode(false)
        val handled = activity.window.decorView.dispatchKeyEvent(event(code, 0))
        val other = FALLBACK[code] ?: return
        if (action == KeyEvent.ACTION_DOWN) {
            if (handled) return
            fallback[code] = downAt
        } else if (fallback.remove(code) == null) return
        val on = focused()
        val taken = activity.window.decorView.dispatchKeyEvent(event(other, KeyEvent.FLAG_FALLBACK or if (handled) KeyEvent.FLAG_CANCELED else 0))
        if (taken && !handled && action == KeyEvent.ACTION_UP && other == KeyEvent.KEYCODE_DPAD_CENTER && on?.rail == false) clicked += on.label
    }

    /** One press held [hold] ms, without waiting after it. */
    fun tap(code: Int, hold: Long = 60) {
        val at = SystemClock.uptimeMillis()
        send(KeyEvent.ACTION_DOWN, code, at)
        frames(hold)
        send(KeyEvent.ACTION_UP, code, at)
    }

    /** One press, and the screen settled after it. */
    fun press(code: Int, times: Int = 1) = repeat(times) {
        tap(code)
        settle()
        path += name(code) + " -> " + (focused()?.let { if (it.whole) it.label else "$it, cut" } ?: "nothing focused")
    }

    /** The window's touch mode, changed the way its root changes it, listeners told. */
    private fun touchMode(on: Boolean) {
        val root = activity.window.decorView.parent
        val m = root.javaClass.getDeclaredMethod("ensureTouchMode", Boolean::class.javaPrimitiveType).apply { isAccessible = true }
        m.invoke(root, on)
    }

    val inTouchMode get() = activity.window.decorView.isInTouchMode

    /** A finger on the window at [at] (px, in the window), down and up. */
    fun touch(at: Offset) {
        val t = SystemClock.uptimeMillis()
        val v = activity.window.decorView
        touchMode(true)
        v.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, at.x, at.y, 0).also { it.source = InputDevice.SOURCE_TOUCHSCREEN })
        frames(60)
        v.dispatchTouchEvent(android.view.MotionEvent.obtain(t, SystemClock.uptimeMillis(), android.view.MotionEvent.ACTION_UP, at.x, at.y, 0).also { it.source = InputDevice.SOURCE_TOUCHSCREEN })
        settle()
        path += "touch at $at -> " + (focused()?.label ?: "nothing focused")
    }

    override fun picture(file: File) {
        val view = activity.window.decorView
        val bitmap = android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
        view.draw(android.graphics.Canvas(bitmap))
        file.parentFile!!.mkdirs()
        file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** The section open now, by its page's title (the rail marks it by colour alone). */
    fun section(): String? = SECTIONS.map(::text).firstOrNull { t -> runCatching { node(t) }.isSuccess }

    /** The hint bar's text: the lowest line of the window, under the page. */
    fun hint(): String {
        fun texts(n: SemanticsNode): List<Pair<SemanticsNode, String>> =
            n.config.getOrNull(SemanticsProperties.Text)?.map { n to it.text }.orEmpty() + n.children.flatMap(::texts)
        return roots().flatMap(::texts).filter { it.first.boundsInRoot.height > 0 }.maxByOrNull { it.first.boundsInRoot.bottom }?.second.orEmpty()
    }

    // --- moves ---

    /** Opens a section with R1 from Home, [ahead] sections after it. */
    fun open(ahead: Int) {
        press(KeyEvent.KEYCODE_BUTTON_R1, ahead)
        until("the page has focus") { focused()?.rail == false }
        settle()
    }

    /**
     * Walks the whole page with the D-pad: every direction from every stop, going back over known moves to the stops
     * with one still to try. A press that only scrolls is tried again until it no longer does. Stops early on the
     * control with the words [to].
     */
    fun walk(to: String? = null, watch: List<String> = emptyList()): Walk {
        val w = Walk()
        w.textsCut += clipped()
        fun look() = watch.filter { it !in w.textsSeen && runCatching { whole(it) }.getOrDefault(false) }.forEach { w.textsSeen += it }
        look()
        val moves = HashMap<String, MutableMap<Int, String>>()
        var now = focused()?.label ?: error("nothing focused")
        page().forEach(w::note)
        fun move(key: Int) {
            val from = now
            while (true) {
                val was = spots()
                val before = bitmap()
                press(key)
                ringCheck(was, before, w)
                page().forEach(w::note)
                look()
                w.textsCut += clipped()
                val f = focused()
                if (f == null) { w.lost += "${name(key)} from $from"; press(KeyEvent.KEYCODE_DPAD_DOWN); break }
                if (f.rail) { press(KeyEvent.KEYCODE_DPAD_RIGHT); break }
                if (f.label != from || still(was, spots())) break
            }
            now = focused()?.label ?: error("nothing focused")
            moves.getOrPut(from) { HashMap() }[key] = now
        }
        repeat(400) {
            if (to != null && focused()?.label == to) return w
            val untried = ARROWS.firstOrNull { it !in moves[now].orEmpty() }
            if (untried != null) return@repeat move(untried)
            // The first step of the shortest known way to a stop with a direction left.
            val seen = hashSetOf(now)
            var edge = moves[now].orEmpty().map { it.key to it.value }.filter { seen.add(it.second) }
            while (edge.isNotEmpty()) {
                edge.firstOrNull { (_, stop) -> ARROWS.any { it !in moves[stop].orEmpty() } }?.let { return@repeat move(it.first) }
                edge = edge.flatMap { (first, stop) -> moves[stop].orEmpty().values.filter(seen::add).map { first to it } }
            }
            return w
        }
        error("the walk never ends")
    }

    fun bitmap(): android.graphics.Bitmap {
        val view = activity.window.decorView
        return android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888).also { view.draw(android.graphics.Canvas(it)) }
    }

    /** The page's scrolling pane on screen: the part of the page a person sees. */
    fun pane(): Rect? = paneNode()?.boundsInRoot

    private fun paneNode(): SemanticsNode? {
        fun find(n: SemanticsNode): SemanticsNode? =
            if (n.config.getOrNull(SemanticsActions.ScrollBy) != null && n.positionInRoot.x >= RAIL * n.layoutInfo.density.density) n else n.children.firstNotNullOfOrNull(::find)
        return roots().firstNotNullOfOrNull(::find)
    }

    /** Scrolls the page [by] px, the focus staying where it is. */
    fun scrollPage(by: Float) {
        paneNode()!!.config[SemanticsActions.ScrollBy].action!!.invoke(0f, by)
        settle()
    }

    /**
     * Where a control differs between two pictures, in the second one's px: [ra] is its place in [a], [rb] in [b], the
     * same size, so a page that scrolled in between is still compared control to control. Null: nothing differs.
     */
    private fun changed(a: android.graphics.Bitmap, ra: Rect, b: android.graphics.Bitmap, rb: Rect): Rect? {
        val w = ra.width.toInt(); val h = ra.height.toInt()
        if (w <= 0 || h <= 0) return null
        fun pixels(bm: android.graphics.Bitmap, r: Rect) = IntArray(w * h).also { bm.getPixels(it, 0, w, r.left.toInt(), r.top.toInt(), w, h) }
        val pa = pixels(a, ra); val pb = pixels(b, rb)
        var x0 = Int.MAX_VALUE; var y0 = Int.MAX_VALUE; var x1 = -1; var y1 = -1
        for (i in pa.indices) {
            val p = pa[i]; val q = pb[i]
            if (p == q) continue
            val d = maxOf(kotlin.math.abs((p shr 16 and 255) - (q shr 16 and 255)), kotlin.math.abs((p shr 8 and 255) - (q shr 8 and 255)), kotlin.math.abs((p and 255) - (q and 255)))
            if (d < 24) continue
            val x = i % w; val y = i / w
            if (x < x0) x0 = x; if (y < y0) y0 = y; if (x > x1) x1 = x; if (y > y1) y1 = y
        }
        return if (x1 < 0) null else Rect(rb.left + x0, rb.top + y0, rb.left + x1 + 1, rb.top + y1 + 1)
    }

    /**
     * After a move from one control of the page to another: the one that took the focus looks different across its whole
     * size, the one that lost it changes back, and the mark is inside the pane. Each control is compared with itself where
     * it was in each picture; a control not wholly in the window in both is not judged.
     */
    private fun ringCheck(was: List<Spot>, before: android.graphics.Bitmap, w: Walk) {
        val from = was.firstOrNull { it.focused } ?: return
        val now = spots()
        val to = now.firstOrNull { it.focused } ?: return
        if (from.rail || to.rail || from.label == to.label) return
        val after = bitmap()
        val reach = 24 * activity.resources.displayMetrics.density
        val window = Rect(0f, 0f, after.width.toFloat(), after.height.toFloat())
        fun around(s: Spot) = Rect(kotlin.math.floor(s.full.left - reach), kotlin.math.floor(s.full.top - reach), kotlin.math.floor(s.full.left - reach) + kotlin.math.ceil(s.full.width + 2 * reach), kotlin.math.floor(s.full.top - reach) + kotlin.math.ceil(s.full.height + 2 * reach))
        fun inWindow(r: Rect) = r.left >= window.left && r.top >= window.top && r.right <= window.right && r.bottom <= window.bottom
        fun covers(c: Rect?, s: Spot) = c != null && c.width >= 0.9f * s.full.width && c.height >= 0.9f * s.full.height
        fun judge(label: String, onFail: (Rect?) -> Unit, ok: (Rect?, Spot) -> Boolean) {
            val s0 = was.firstOrNull { it.label == label } ?: return
            val s1 = now.firstOrNull { it.label == label } ?: return
            val r0 = around(s0); val r1 = around(s1)
            if (!inWindow(r0) || !inWindow(r1)) return
            w.ringChecks++
            val c = changed(before, r0, after, r1)
            if (!ok(c, s1)) onFail(c)
        }
        judge(to.label, { w.unmarked += to.label }) { c, s -> covers(c, s) }
        judge(from.label, { w.ringLeft += from.label }) { c, s -> covers(c, s) }
        val pane = pane()
        judge(to.label, { c -> w.ringCut += "${to.label} [mark $c, pane $pane]" }) { c, _ -> c == null || pane == null || (c.top >= pane.top - 1 && c.bottom <= pane.bottom + 1) }
    }

    companion object {
        const val PAD = 1
        const val RAIL = 64
        /** The rail's sections, in order. */
        val SECTIONS = listOf("nav_home", "nav_input", "nav_screens", "nav_apps", "nav_guides", "nav_touch", "nav_panel", "nav_settings")
        // keyCodeToString gives numbers here.
        private val NAMES = mapOf(19 to "UP", 20 to "DOWN", 21 to "LEFT", 22 to "RIGHT", 96 to "A", 97 to "B", 102 to "L1", 103 to "R1", 108 to "START")
        fun name(key: Int) = NAMES[key] ?: KeyEvent.keyCodeToString(key).removePrefix("KEYCODE_")
        val ARROWS = listOf(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_LEFT)
        private val FALLBACK = mapOf(
            KeyEvent.KEYCODE_BUTTON_A to KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_BUTTON_B to KeyEvent.KEYCODE_BACK,
            KeyEvent.KEYCODE_BUTTON_START to KeyEvent.KEYCODE_DPAD_CENTER,
        )
    }
}

/** What a walk over a page saw. */
class Walk {
    private val all = LinkedHashMap<String, Spot>()
    private val whole = HashSet<String>()
    val stops = LinkedHashSet<String>()
    private val cutStops = LinkedHashSet<String>()
    /** Moves that left nothing focused. */
    val lost = mutableListOf<String>()

    fun note(s: Spot) {
        all[s.label] = s
        if (s.whole) whole += s.label
        if (s.focused) { stops += s.label; if (!s.whole) cutStops += s.toString() }
    }

    fun seen(): Collection<Spot> = all.values

    /** Moves where the focus mark was checked (none scrolled). */
    var ringChecks = 0

    /** Controls that took the focus without looking any different. */
    val unmarked = LinkedHashSet<String>()
    /** Controls that still looked focused after the focus left them. */
    val ringLeft = LinkedHashSet<String>()
    /** Focus marks drawn past the pane's edge. */
    val ringCut = LinkedHashSet<String>()

    /** Texts seen whole in their box but cut inside it. */
    val textsCut = LinkedHashSet<String>()

    /** Watched texts that were whole on screen at some point. */
    val textsSeen = mutableSetOf<String>()

    /** Disabled controls the D-pad passes without ever showing them whole. */
    fun disabledCut(): List<String> = all.values.filter { it.clickable && !it.enabled && it.label !in whole }.map { "disabled, never whole: $it" }

    /** What is wrong with the page: a control that is missing, never whole on screen, or never focused though enabled. */
    fun problems(expected: List<String>): List<String> =
        expected.filter { e -> all.values.none { it.clickable && it.label == e } }.map { "missing: $it" } +
            all.values.filter { it.clickable && it.enabled && it.label !in whole }.map { "never whole: $it" } +
            all.values.filter { it.clickable && it.enabled && it.label !in stops }.map { "not reached: $it" } +
            cutStops.map { "focused but cut: $it" } + lost.map { "focus lost: $it" } + textsCut.map { "text cut: $it" } +
            unmarked.map { "focus not shown: $it" } + ringLeft.map { "focus still shown after leaving: $it" } + ringCut.map { "focus mark cut: $it" }
}

/**
 * The real bottom panel (its service, state and actions) in its window on the bottom screen, with a game on top, driven
 * by touch only, as on the DS: the window never takes the pad.
 */
class BottomPanel(rule: ComposeTestRule, lang: String = "en", scale: Float = 1f, root: Boolean = true) : Device(rule) {
    private val controller: org.robolectric.android.controller.ServiceController<com.brumeh.pockethinge.panel.PanelService>

    init {
        FakeShell.on = root
        FakeShell.answers.clear()
        FakeShell.answers[SCREEN_MODE] = "1"
        org.robolectric.shadows.ShadowBuild.setManufacturer("AYANEO")
        org.robolectric.shadows.ShadowBuild.setModel("Pocket DS")
        // The window's resources come from the app's configuration here (not its display's): the bottom screen's.
        RuntimeEnvironment.setQualifiers("$lang-w${Screen.BOTTOM.w}dp-h${Screen.BOTTOM.h}dp-land-${Screen.BOTTOM.dpi}dpi")
        RuntimeEnvironment.setFontScale(scale)
        // The bottom screen is display 2.
        val spare = org.robolectric.shadows.ShadowDisplayManager.addDisplay("$lang-w${Screen.BOTTOM.w}dp-h${Screen.BOTTOM.h}dp-land-${Screen.BOTTOM.dpi}dpi")
        if (spare != com.brumeh.pockethinge.panel.PanelLogic.BOTTOM) {
            org.robolectric.shadows.ShadowDisplayManager.addDisplay("$lang-w${Screen.BOTTOM.w}dp-h${Screen.BOTTOM.h}dp-land-${Screen.BOTTOM.dpi}dpi")
            org.robolectric.shadows.ShadowDisplayManager.removeDisplay(spare)
        }
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(true)
        // The user's switch, as Home's Bottom panel card sets it.
        (app as com.brumeh.pockethinge.PocketHingeApp).panel.set(true)
        // A game on top, AYANEO's launcher on the bottom.
        FakeShell.answers["dumpsys activity activities"] = """
            Display #0 (activities from top to bottom):
              * Task{dd145c9 #422 type=standard A=10159:$GAME U=0 visible=true visibleRequested=true mode=fullscreen translucent=false sz=1}
            Display #2 (activities from top to bottom):
              * Task{f29cc01 #328 type=home U=0 visible=true visibleRequested=true mode=fullscreen translucent=false sz=1}
            ${com.brumeh.pockethinge.panel.PanelLogic.SPLIT}
              Window #1 Window{abc u0 com.ayaneo.home}:
                mDisplayId=2 rootTaskId=1
                isVisible=true
        """.trimIndent()
        controller = Robolectric.buildService(com.brumeh.pockethinge.panel.PanelService::class.java)
        try {
            controller.create().startCommand(0, 1)
            org.robolectric.shadows.ShadowChoreographer.setPaused(true)
            org.robolectric.shadows.ShadowChoreographer.setFrameDelay(Duration.ofMillis(FRAME))
            runCatching { until("the panel is up on the bottom screen") { view() != null } }.onFailure {
                val app = app as com.brumeh.pockethinge.PocketHingeApp
                error("no panel: shell ${app.shell.status.value}, displays ${app.getSystemService(android.hardware.display.DisplayManager::class.java).displays.map { it.displayId }}, " +
                    "windows ${android.view.inspector.WindowInspector.getGlobalWindowViews().map { "${it.javaClass.simpleName}@${it.display?.displayId}" }}, commands ${FakeShell.commands.map { it.take(40) }}")
            }
            settle()
        } catch (e: Throwable) {
            close()
            throw e
        }
    }

    private fun view(): android.view.View? = android.view.inspector.WindowInspector.getGlobalWindowViews()
        .firstOrNull { it.isAttachedToWindow && it.display?.displayId == com.brumeh.pockethinge.panel.PanelLogic.BOTTOM }

    override fun windows(): List<android.view.View> = listOfNotNull(view())

    override fun close() {
        controller.destroy()
        endBackground()
        shadowOf(Looper.getMainLooper()).idle()
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
    }

    /** The panel's size in px and its density. */
    val size get() = view()!!.let { androidx.compose.ui.geometry.Size(it.width.toFloat(), it.height.toFloat()) }
    val density get() = view()!!.resources.displayMetrics.density

    /** A finger down and up at [at] (px in the panel) after [hold] ms. */
    fun touch(at: Offset, hold: Long = 80) {
        val v = view() ?: error("no panel")
        val t = SystemClock.uptimeMillis()
        fun e(action: Int) = android.view.MotionEvent.obtain(t, SystemClock.uptimeMillis(), action, at.x, at.y, 0).also { it.source = InputDevice.SOURCE_TOUCHSCREEN }
        v.dispatchTouchEvent(e(android.view.MotionEvent.ACTION_DOWN))
        frames(hold)
        v.dispatchTouchEvent(e(android.view.MotionEvent.ACTION_UP))
        settle()
        path += "touch at $at -> ${page().map { it.label }}"
    }

    /** A finger on the control that says [words]. */
    fun tap(words: String) {
        val s = page().firstOrNull { it.label == words } ?: error("no control says \"$words\": ${page()}")
        check(s.whole) { "tapped while cut: $s" }
        touch(s.shown.center)
    }

    override fun picture(file: File) {
        val view = view() ?: return
        val bitmap = android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
        view.draw(android.graphics.Canvas(bitmap))
        file.parentFile!!.mkdirs()
        file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    companion object {
        const val GAME = "com.retroarch.aarch64"
    }
}
