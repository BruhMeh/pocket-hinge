package com.brumeh.pockethinge.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.onFocusedBoundsChanged
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import androidx.compose.runtime.compositionLocalOf
import com.brumeh.pockethinge.R
import androidx.compose.ui.res.stringResource
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.foundation.focusable
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex

/**
 * An accent ring 3 dp outside the control with a soft halo, and the control grows a little. These handhelds are driven with a D-pad, and
 * Material's focus overlay is too faint to find; the gap keeps the ring apart from a filled accent
 * button. Drawn outside the bounds, so scrolling containers need a few dp of padding. A focused
 * control draws above its siblings (put this first in the chain, so the z-index is the item's own).
 * With [inset], for rows in a list and the side rail, a thinner ring sits 2 dp inside the bounds,
 * with no halo or growth, so it never reaches a neighbour.
 */
fun Modifier.focusRing(radius: Int = 24, inset: Boolean = false): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    // Follows the system animator scale, so "Remove animations" leaves only the ring.
    val grow by animateFloatAsState(if (focused && !inset) 1f else 0f, tween(120), label = "focus")
    val accent = MaterialTheme.colorScheme.primary
    // Every control of a page is known with its place, for the first key after a touch.
    val controls = LocalPageControls.current?.takeIf { LocalInPane.current }
    val own = remember { FocusRequester() }
    val key = remember { Any() }
    if (controls != null) androidx.compose.runtime.DisposableEffect(controls) {
        controls.add(key, own)
        onDispose { controls.remove(key) }
    }
    this
        .zIndex(if (focused) 1f else 0f)
        .onFocusChanged {
            focused = it.hasFocus
            if (it.isFocused) controls?.keep = own
        }
        .then(if (controls != null) Modifier.focusRequester(own).onGloballyPositioned { controls.placed(key, it) } else Modifier)
        .graphicsLayer { val s = 1f + (focusScale(size.width, FocusLook.GROW_SIDE.dp.toPx()) - 1f) * grow; scaleX = s; scaleY = s }
        .drawWithContent {
            drawContent()
            if (!focused) return@drawWithContent
            if (inset) {
                val w = 2.5.dp.toPx()
                val o = 2.dp.toPx() + w / 2
                drawRoundRect(accent, Offset(o, o), Size(size.width - 2 * o, size.height - 2 * o), CornerRadius(maxOf(0f, radius.dp.toPx() - o)), Stroke(w))
                return@drawWithContent
            }
            fun ring(centre: Float, width: Float, color: Color) {
                val o = centre.dp.toPx()
                drawRoundRect(
                    color, Offset(-o, -o), Size(size.width + 2 * o, size.height + 2 * o),
                    CornerRadius(radius.dp.toPx() + o), Stroke(width.dp.toPx()),
                )
            }
            ring(FocusLook.HALO_CENTRE, FocusLook.HALO_STROKE, accent.copy(alpha = 0.22f))
            ring(FocusLook.RING_CENTRE, FocusLook.RING_STROKE, accent)
        }
}

/**
 * The outside ring's geometry in dp: the ring 3-6 dp out, the halo 6-10 dp out, and the control
 * grows at most 2 dp a side, so nothing reaches past [REACH]. Two ring controls sit [FocusGap]
 * apart, so a halo never lies over its neighbour.
 */
object FocusLook {
    const val RING_STROKE = 3f
    const val RING_CENTRE = 4.5f
    const val HALO_STROKE = 4f
    const val HALO_CENTRE = 8f
    const val GROW_SIDE = 2f
    const val REACH = HALO_CENTRE + HALO_STROKE / 2 + GROW_SIDE
}

/** A focused control's scale: at most 4 %, and at most [growSide] on each side, so a wide card stays inside the list's padding. */
fun focusScale(width: Float, growSide: Float): Float = 1f + minOf(0.04f, 2 * growSide / maxOf(1f, width))

/**
 * D-pad left/right move a Slider by one [step] and commit it at once. Material's Slider lets them
 * move focus to the next control instead, so without a touch screen no slider could be changed
 * (Pocket ACE). Left/right are kept even at either end, so a press never jumps out of the row.
 */
fun Modifier.dpadSlider(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    step: Float,
    onCommit: (Float) -> Unit,
): Modifier = onPreviewKeyEvent { e ->
    val dir = when (e.key) {
        Key.DirectionLeft -> -1
        Key.DirectionRight -> 1
        else -> return@onPreviewKeyEvent false
    }
    if (e.type == KeyEventType.KeyDown) onCommit((value + dir * step).coerceIn(range.start, range.endInclusive))
    true
}

/**
 * The control a screen wants the D-pad to start on (its main action), set by the screen while it is
 * shown; null starts on the page's first control. MainActivity focuses it when a section opens.
 */
val LocalPageStart = compositionLocalOf { mutableStateOf<FocusRequester?>(null) }

/**
 * Scrolling to a focused control keeps [margin] px of what is around it in view, so a card's title
 * shows with its first row. Less when the control and both margins do not fit.
 */
@OptIn(ExperimentalFoundationApi::class)
class FocusMarginSpec(private val margin: Float) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
        placeScroll(offset, size, containerSize, margin, quietPlace)
}

/**
 * Set while the first key after a touch places the focus on a control that is already whole on screen: that key only
 * shows the ring, so neither the focus margin nor a card's band scrolls for it. The margin works again from the next key.
 */
var quietPlace = false

/**
 * How far to scroll for a focused control at [offset]..+[size]: none at all while [quiet] (the control the first key
 * picks is whole, and one Android focused on its way out of touch mode, cut off or off screen, must not move the page
 * either), else [marginScroll]. A request that gets no scroll counts as done, so none waits for the quiet to end.
 */
fun placeScroll(offset: Float, size: Float, containerSize: Float, margin: Float, quiet: Boolean): Float =
    if (quiet) 0f else marginScroll(offset, size, containerSize, margin)

/**
 * Runs [place] with [quietPlace] on, and keeps it on for the few frames the focus move's own scroll requests and a
 * card's band take to come in. True when [place] placed the focus.
 */
fun placeQuietly(scope: kotlinx.coroutines.CoroutineScope, place: () -> Boolean): Boolean {
    quietPlace = true
    val placed = runCatching(place).getOrDefault(false)
    // Nothing placed: the page goes back to its top and its start, which scrolls as usual.
    if (!placed) { quietPlace = false; return false }
    scope.launch { repeat(QUIET_FRAMES) { withFrameNanos { } }; quietPlace = false }
    return true
}

private const val QUIET_FRAMES = 6

/** Kept around a focused control when it is scrolled into view (the theme's FocusMarginSpec). */
val FOCUS_MARGIN = 64.dp

/**
 * How far below a [focusBand]'s top a focused control may end and still bring the band in. Kept
 * small enough that the band and both focus margins fit the top screen's pane.
 */
val FOCUS_BAND = 240.dp

/** The bottom of the band to bring in for a control ending [controlBottom] below the band's top; null past [reach]. */
fun bandBottom(controlBottom: Float, reach: Float): Float? = controlBottom.takeIf { it <= reach }

/**
 * Keeps the text that belongs to a control in view with it: a card's title with its first control,
 * a confirm's question with its buttons. When a control inside gains focus and ends within [reach]
 * of this container's top, the band from the top down to the control is brought into view, one
 * frame after the focus move's own scroll (which keeps the margin around the control alone).
 */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.focusBand(reach: androidx.compose.ui.unit.Dp = FOCUS_BAND): Modifier = composed {
    val requester = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    val reachPx = with(LocalDensity.current) { reach.toPx() }
    // Plain holders, not state: nothing here draws.
    val box = remember { arrayOfNulls<LayoutCoordinates>(2) }
    this
        .bringIntoViewRequester(requester)
        .onGloballyPositioned { box[0] = it }
        .onFocusedBoundsChanged { c ->
            // Also called as the page scrolls: act only when another control takes focus.
            if (c === box[1]) return@onFocusedBoundsChanged
            box[1] = c
            val self = box[0] ?: return@onFocusedBoundsChanged
            if (c == null) return@onFocusedBoundsChanged
            scope.launch {
                withFrameNanos { }
                // Focus only passed through here (a removed control's focus can land on another first): no band, or
                // it would be the newest request and scroll the page away from where focus ended.
                if (box[1] !== c || !c.isAttached || !self.isAttached) return@launch
                // The first key after a touch only shows the ring: no band for it.
                if (quietPlace) return@launch
                val bottom = bandBottom(self.localBoundingBoxOf(c, clipBounds = false).bottom, reachPx) ?: return@launch
                requester.bringIntoView(androidx.compose.ui.geometry.Rect(0f, 0f, self.size.width.toFloat(), bottom))
            }
        }
}

/**
 * Brings [requesters] into view in order, then once more after the page has settled. A bring-into-view call throws when a
 * newer one that doesn't nest with it comes in (a card's focus band, a frame after a focus move, does): the calls after it
 * were never made, and a focused control stayed under the page's foot. In view already, the second pass moves nothing.
 */
@OptIn(ExperimentalFoundationApi::class)
suspend fun bringIntoViewSettled(vararg requesters: androidx.compose.foundation.relocation.BringIntoViewRequester?) {
    repeat(2) { pass ->
        if (pass == 1) kotlinx.coroutines.delay(200)
        requesters.forEach { r ->
            try {
                r?.bringIntoView()
            } catch (e: kotlinx.coroutines.CancellationException) {
                // Only the call was cut short; the effect itself leaving still ends here.
                kotlin.coroutines.coroutineContext.ensureActive()
            }
        }
    }
}

/**
 * Focus to this control after the focused one was removed (a list closed, a button swapped for another). Compose then
 * clears the window's focus and Android puts it back on a control higher up the page for a moment; that control's
 * scroll request stays queued when this one is already in view, and the page scrolls away from the focus. Two frames
 * later the page has started moving, so [views] brought in now replace that scroll. False when nothing took the focus.
 */
@OptIn(ExperimentalFoundationApi::class)
suspend fun FocusRequester.focusAfterSwap(vararg views: androidx.compose.foundation.relocation.BringIntoViewRequester?): Boolean {
    if (!placeFocus()) return false
    withFrameNanos { }
    withFrameNanos { }
    // Android's own refocus of the page's first control can land after this request: ask once more if it did, and the
    // guard counts from there.
    if (!holdsFocus()) placeFocus()
    bringIntoViewSettled(*views)
    return true
}

/** [focusAfterSwap] with nothing more to bring into view. */
@OptIn(ExperimentalFoundationApi::class)
suspend fun FocusRequester.focusAfterSwap(): Boolean = focusAfterSwap(*emptyArray())

/**
 * Focus placed for the user: requested, and the click guard armed once this control holds it, so a quick second A
 * does not press a control nobody has seen yet. False when the request failed.
 */
fun FocusRequester.placeFocus(): Boolean {
    if (runCatching { requestFocus() }.isFailure) return false
    if (holdsFocus()) armClickGuard()
    return true
}

/**
 * True when this requester's control, or a control inside it (a group), has focus now. Compose sends focus callbacks
 * later, so the answer is read from the focus state itself: only a focused control can be captured, and a focused
 * child can be saved only where one is inside.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
fun FocusRequester.holdsFocus(): Boolean =
    runCatching { captureFocus().also { if (it) freeFocus() } || saveFocusedChild() }.getOrDefault(false)

/**
 * The focusable controls of the shown page (every [focusRing]), where they are, and the page's pane, so the first key
 * after a touch can focus one that is on screen instead of scrolling back to the page's start.
 */
class PageControls {
    private class Entry(val requester: FocusRequester) { var at: LayoutCoordinates? = null }
    private val entries = LinkedHashMap<Any, Entry>()
    /** Where each start a page names ([startable]) is, by its requester. */
    private val startsAt = HashMap<FocusRequester, LayoutCoordinates>()
    /** The page's scrolling pane, set by the page while it is shown. */
    internal var pane: LayoutCoordinates? = null
    internal var scroll: ScrollState? = null
    /**
     * The control that has the focus now (a text field being typed in names itself): leaving touch mode, Android hands the
     * focus to the window's first control, so a control the first key keeps takes it back from this.
     */
    var keep: FocusRequester? = null
    /** Keys the page has seen: a focus placed for the user stops taking the focus back once one comes. */
    var keys = 0
    /** Whether the page may go to its top now: only right after the activity placed its focus. */
    val top = ArrivalTop()
    /** No control of the page can take focus: the pane itself is the stop, with no ring. */
    val paneStop = mutableStateOf(false)
    val paneFocus = FocusRequester()
    /** The [textOnly] stop that has the focus. */
    internal var text: Any? = null

    /** No control on the page: only text, which the pane scrolls. */
    val isEmpty get() = entries.isEmpty()

    internal fun add(key: Any, requester: FocusRequester) { entries[key] = Entry(requester) }
    internal fun remove(key: Any) { entries.remove(key) }
    internal fun placed(key: Any, at: LayoutCoordinates) { entries[key]?.at = at }
    internal fun startPlaced(requester: FocusRequester, at: LayoutCoordinates) { startsAt[requester] = at }
    internal fun startGone(requester: FocusRequester) { startsAt.remove(requester) }

    /** The pane in the window, less [top] and [bottom] px where a control is not whole (its ring, the fade at the foot). */
    fun shown(top: Float, bottom: Float): androidx.compose.ui.geometry.Rect? =
        pane?.takeIf { it.isAttached }?.boundsInWindow()?.let { it.copy(top = it.top + top, bottom = it.bottom - bottom) }

    /**
     * D-pad Right from the control at [from] (window px): the nearest control to its right on the same row takes the
     * focus. False when there is none: then Right does nothing (Compose's own search could pick a far control, the top
     * bar's Refresh).
     */
    fun focusRightOnRow(from: androidx.compose.ui.geometry.Rect): Boolean {
        val list = entries.values.toList()
        val shown = list.map { e -> e.at?.takeIf { it.isAttached }?.boundsInWindow() ?: androidx.compose.ui.geometry.Rect.Zero }
        return rightOnRow(from, shown).any { i ->
            runCatching { list[i].requester.requestFocus() }
            list[i].requester.holdsFocus()
        }
    }

    /** The page's first control that takes the focus, top to bottom, scrolled into view or not. False when none does. */
    fun focusFirst(): Boolean {
        val list = entries.values.mapNotNull { e -> e.at?.takeIf { it.isAttached }?.let { e.requester to it.positionInWindow() } }
        return list.sortedWith(compareBy({ it.second.y }, { it.second.x })).any { (r, _) ->
            runCatching { r.requestFocus() }
            r.holdsFocus()
        }
    }

    /**
     * The page's start ([named], when it is placed) if it is whole inside [page] (window px), else the topmost
     * control that is. False when none takes the focus.
     */
    fun focusOnScreen(page: androidx.compose.ui.geometry.Rect, named: FocusRequester?): Boolean {
        val list = entries.values.toList()
        val namedAt = named?.let { startsAt[it] }?.takeIf { it.isAttached }
        val requesters = list.map { it.requester } + listOfNotNull(named.takeIf { namedAt != null })
        val coords = list.map { e -> e.at?.takeIf { it.isAttached } } + listOfNotNull(namedAt)
        val shown = coords.map { it?.boundsInWindow() ?: androidx.compose.ui.geometry.Rect.Zero }
        val full = coords.map { c -> c?.let { Size(it.size.width.toFloat(), it.size.height.toFloat()) } ?: Size(1f, 1f) }
        return onScreenOrder(shown, full, page, if (namedAt != null) list.size else null).any { i ->
            runCatching { requesters[i].requestFocus() }
            requesters[i].holdsFocus()
        }
    }
}

val LocalPageControls = compositionLocalOf<PageControls?> { null }

/**
 * A page goes to its top only for an arrival: when the activity placed its focus (a section or page opened with the
 * pad, a start named late while no key moved since), never for the first key after a touch, which only shows the ring
 * where the user scrolled to, and never after any key. The page asks [take] when it gets the focus or a late start.
 */
class ArrivalTop {
    private var pending = false

    /** The activity placed the page's focus for an arrival. */
    fun placed() { pending = true }

    /** A key, or the first key after a touch: whatever the page does next is not an arrival. */
    fun cancel() { pending = false }

    /** True once after [placed], with no [cancel] since: the page may go to its top. */
    fun take(): Boolean = pending.also { pending = false }
}

/**
 * The controls ([shown], window px, empty when not on screen) to the right of [from] on its row, nearest first: they
 * overlap it vertically and start at or past its right edge.
 */
fun rightOnRow(from: androidx.compose.ui.geometry.Rect, shown: List<androidx.compose.ui.geometry.Rect>): List<Int> =
    shown.indices.filter { i ->
        val r = shown[i]
        r.width > 0 && r.height > 0 && r.left >= from.right - 1 && r.top < from.bottom && r.bottom > from.top
    }.sortedWith(compareBy<Int>({ shown[it].left - from.right }, { kotlin.math.abs(shown[it].center.y - from.center.y) }))

/** Where a page's first focus lands, tried in this order: its named start, its first control, else the pane itself. */
enum class Arrival { START, FIRST, PANE }

/** The first of [start], [first] that takes the focus (each is tried only if the one before did not), else the pane. */
fun arrival(start: () -> Boolean, first: () -> Boolean): Arrival = when {
    start() -> Arrival.START
    first() -> Arrival.FIRST
    else -> Arrival.PANE
}

/** Without access, Settings starts on Grant while Shizuku waits only for Hinge's permission, else on the guide. */
enum class AccessStart { NONE, GRANT, GUIDE }

fun accessStart(hasRoot: Boolean, hasShell: Boolean, shizukuNeedsPermission: Boolean): AccessStart = when {
    hasRoot || hasShell -> AccessStart.NONE
    shizukuNeedsPermission -> AccessStart.GRANT
    else -> AccessStart.GUIDE
}

/**
 * Which parts of a run of text between two controls need a D-pad stop, by their place ([parts]: top..bottom px, in
 * order), the [pane]'s height and the focus [margin] kept around a focused control. Going down, a part shows whole
 * when the next stop below, or the control after the run, takes the focus; going up, when the stop above, or the
 * control before the run, does. A control's own height is taken as one more margin. A part that would be passed
 * unseen either way is a stop; a run that fits needs none.
 */
fun textStops(parts: List<ClosedFloatingPointRange<Float>>, pane: Float, margin: Float): Set<Int> {
    if (parts.isEmpty()) return emptySet()
    val stops = HashSet<Int>()
    // From the control after the run, or from a stop below: how far up the pane then shows.
    var below = parts.maxOf { it.endInclusive }
    var reach = pane - 2 * margin
    for (i in parts.indices.reversed()) {
        if (below - parts[i].start > reach) { stops += i; below = parts[i].endInclusive; reach = pane - margin }
    }
    var above = parts.minOf { it.start }
    reach = pane - 2 * margin
    for (i in parts.indices) {
        if (parts[i].endInclusive - above > reach) { stops += i; above = parts[i].start; reach = pane - margin }
    }
    return stops
}

/** One run of text between two controls; its parts are marked with [textStop]. */
class TextRun {
    internal val parts = androidx.compose.runtime.mutableStateMapOf<Any, ClosedFloatingPointRange<Float>>()
    internal var pane by androidx.compose.runtime.mutableFloatStateOf(Float.MAX_VALUE)
    internal var margin = 0f
    internal val stops by androidx.compose.runtime.derivedStateOf {
        val sorted = parts.entries.sortedBy { it.value.start }
        textStops(sorted.map { it.value }, pane, margin).map { sorted[it].key }.toSet()
    }
}

@Composable
fun rememberTextRun(): TextRun = remember { TextRun() }

/**
 * A part of [run]: a D-pad stop, with a row's ring and no action, only when [textStops] says the D-pad would otherwise
 * pass it without showing it whole, measured on screen (larger text and longer translations count).
 */
fun Modifier.textStop(run: TextRun): Modifier = composed {
    val key = remember { Any() }
    val controls = LocalPageControls.current
    val margin = with(LocalDensity.current) { FOCUS_MARGIN.toPx() }
    androidx.compose.runtime.DisposableEffect(run) { onDispose { run.parts.remove(key) } }
    focusRing(12, inset = true)
        .onGloballyPositioned { c ->
            // In the page's content, not the window: a scroll moves nothing here, so it writes no state.
            val pane = controls?.pane?.takeIf { it.isAttached }
            val top = pane?.localPositionOf(c, androidx.compose.ui.geometry.Offset.Zero)?.y?.plus(controls.scroll?.value ?: 0) ?: c.positionInWindow().y
            val at = top..(top + c.size.height)
            if (run.parts[key] != at) run.parts[key] = at
            run.margin = margin
            pane?.size?.height?.toFloat()?.let { if (run.pane != it) run.pane = it }
        }
        .focusProperties { canFocus = key in run.stops }
        .textOnly()
        .focusable()
}

/** A stop that is only read: A on it does nothing, so [dpadScrollPane] must not scroll it into view either. */
fun Modifier.textOnly(): Modifier = composed {
    val controls = LocalPageControls.current
    val key = remember { Any() }
    onFocusChanged { if (it.isFocused) controls?.text = key else if (controls?.text === key) controls.text = null }
}

/** Asks for the page's start to take the focus again ([refocusPage]); read by the activity. */
val pageRefocus = androidx.compose.runtime.mutableIntStateOf(0)

/**
 * A card that goes away with the button that had the focus (a crash card, the touch lock): focus goes to the page's
 * start as it is once the card is gone, with the guard armed. The card calls it only when the focus was in it.
 */
fun refocusPage() { pageRefocus.intValue++ }

/** True inside a page's scrolling pane: its controls register with [PageControls], the top bar's do not. */
val LocalInPane = compositionLocalOf { false }

/**
 * Names [r] the page's start while no other start is named: a card that needs the focus first (a crash, the touch
 * lock, a screen off) names itself over it, and [r] comes back once that card is gone.
 */
@Composable
fun StartWhenFree(r: FocusRequester) {
    val start = LocalPageStart.current
    androidx.compose.runtime.LaunchedEffect(r) { androidx.compose.runtime.snapshotFlow { start.value }.collect { if (it == null) start.value = r } }
    androidx.compose.runtime.DisposableEffect(r) { onDispose { if (start.value === r) start.value = null } }
}

/**
 * [focusRequester] for a control (or group) a page names as its start: its place is noted too, so the first key after
 * a touch can tell whether the start is whole on screen before asking it for focus (a focused control scrolls itself
 * into view).
 */
fun Modifier.startable(requester: FocusRequester): Modifier = composed {
    val controls = LocalPageControls.current
    if (controls != null) androidx.compose.runtime.DisposableEffect(controls, requester) { onDispose { controls.startGone(requester) } }
    focusRequester(requester).then(if (controls != null) Modifier.onGloballyPositioned { controls.startPlaced(requester, it) } else Modifier)
}

/**
 * Which controls are whole on screen, best first: [start] (the page's start), then top to bottom and left to right.
 * [shown] is each one's clipped bounds in the window and [full] its size; whole means not clipped and inside [page].
 */
fun onScreenOrder(
    shown: List<androidx.compose.ui.geometry.Rect>,
    full: List<Size>,
    page: androidx.compose.ui.geometry.Rect,
    start: Int?,
): List<Int> =
    shown.indices.filter { i ->
        val r = shown[i]
        r.width >= full[i].width - 1 && r.height >= full[i].height - 1 && r.width > 0 && r.height > 0 &&
            r.left >= page.left - 1 && r.right <= page.right + 1 && r.top >= page.top - 1 && r.bottom <= page.bottom + 1
    }.sortedWith(compareBy<Int>({ it != start }, { shown[it].top }, { shown[it].left }))

/** A control whose bottom is [contentBottom] down the page shows with [margin] below it at scroll 0. */
fun fitsAtTop(contentBottom: Float, height: Float, margin: Float): Boolean = contentBottom + margin <= height

/** How far to scroll so [offset]..[offset]+[size] shows with [margin] on both sides, as far as it fits. */
fun marginScroll(offset: Float, size: Float, containerSize: Float, margin: Float): Float {
    val m = margin.coerceAtMost(((containerSize - size) / 2).coerceAtLeast(0f))
    val before = offset - m
    val after = offset + size + m - containerSize
    return when {
        before < 0 -> before
        after > 0 -> minOf(after, before)
        else -> 0f
    }
}

/**
 * D-pad Down/Up with nothing focusable further that way scrolls the page by two thirds of its
 * height, focus staying where it is, so text and disabled controls below the last focus stop can be
 * read. [dpadScrollKeys] goes on the page root, so the top bar's buttons
 * count too; [dpadScrollPane] on the scrolling column, which scrolls [state].
 */
class DpadScroll(val state: ScrollState) {
    internal var pane: LayoutCoordinates? = null
    internal var focused: LayoutCoordinates? = null
}

@Composable
fun rememberDpadScroll(): DpadScroll = rememberScrollState().let { remember(it) { DpadScroll(it) } }

/** On the scrolling column. A click key on a control out of view ([outOfView]) only scrolls it back; the next one presses it. */
fun Modifier.dpadScrollPane(d: DpadScroll): Modifier = composed {
    val scope = rememberCoroutineScope()
    val margin = with(LocalDensity.current) { FOCUS_MARGIN.toPx() }
    val controls = LocalPageControls.current
    // The press that scrolled: its repeats and its up press nothing either.
    val scrolled = remember { booleanArrayOf(false) }
    onGloballyPositioned { d.pane = it }.onPreviewKeyEvent { e ->
        if (e.nativeKeyEvent.keyCode !in ClickGuard.CLICK_KEYS) return@onPreviewKeyEvent false
        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent scrolled[0].also { scrolled[0] = false }
        if (e.nativeKeyEvent.repeatCount > 0) return@onPreviewKeyEvent scrolled[0]
        scrolled[0] = false
        val pane = d.pane?.takeIf { it.isAttached }
        val f = d.focused?.takeIf { it.isAttached }
        if (pane == null || f == null || roundHold.value || controls?.text != null) return@onPreviewKeyEvent false
        // From its centre: the focus ring's growth is not part of the control.
        val size = f.size.height.toFloat()
        val top = pane.localPositionOf(f, Offset(f.size.width / 2f, size / 2)).y - size / 2
        val by = outOfView(top, size, pane.size.height.toFloat(), margin)
        // At the page's end nothing can bring it closer: it is pressed.
        if (by == 0f || (by < 0 && !d.state.canScrollBackward) || (by > 0 && !d.state.canScrollForward)) return@onPreviewKeyEvent false
        scrolled[0] = true
        scope.launch { d.state.animateScrollBy(by) }
        true
    }
}

/**
 * How far to scroll for a control at [top], [size] tall, before A may press it; 0: enough of it shows in a pane
 * [height] tall. 1 px past an edge is still in view, and so is a control taller than the pane that covers half of it.
 */
fun outOfView(top: Float, size: Float, height: Float, margin: Float): Float {
    val bottom = top + size
    val seen = if (size > height) minOf(bottom, height) - maxOf(top, 0f) >= height / 2 else top >= -1f && bottom <= height + 1f
    return if (seen) 0f else marginScroll(top, size, height, margin)
}

@OptIn(ExperimentalFoundationApi::class)
fun Modifier.dpadScrollKeys(d: DpadScroll): Modifier = composed {
    val scope = rememberCoroutineScope()
    val margin = with(LocalDensity.current) { 16.dp.toPx() }
    onFocusedBoundsChanged { d.focused = it }.onKeyEvent { e ->
        val down = e.key == Key.DirectionDown
        if (e.type != KeyEventType.KeyDown || (!down && e.key != Key.DirectionUp) || roundHold.value) return@onKeyEvent false
        val before = d.focused
        val pane = d.pane ?: return@onKeyEvent false
        scope.launch {
            // The focus move runs after this handler: still on the same control a frame later, nothing was that way.
            withFrameNanos { }
            if (d.focused !== before || !pane.isAttached) return@launch
            val r = before?.takeIf { it.isAttached }?.let { pane.localBoundingBoxOf(it, clipBounds = false) }
            val by = dpadScrollStep(pane.size.height.toFloat(), r?.top, r?.bottom, down, margin)
            if (by > 0f) d.state.animateScrollBy((if (down) 1f else -1f) * by)
        }
        false
    }
}

/**
 * How far one press scrolls a pane [height] tall: two thirds of it, also past the last focusable
 * control, so text below it (Battery's Health card) can be read; the scroll stops at the end. A
 * focused control scrolled out of view comes back with the next focus move.
 */
@Suppress("UNUSED_PARAMETER")
fun dpadScrollStep(height: Float, top: Float?, bottom: Float?, down: Boolean, margin: Float): Float = height * 2f / 3f

/**
 * A top bar's back arrow: tappable, but never a D-pad stop. B goes back on every screen (the hint bar
 * says so), and focus that loses its control fell on the arrow, where the next A left the page; in
 * landscape Left then reaches the rail instead.
 */
fun Modifier.backArrow(): Modifier = focusRing(inset = true).focusProperties { canFocus = false }

/** True where the side rail is shown (landscape): it and B go back, so no back arrow is drawn. */
val LocalRailShown = compositionLocalOf { false }

/** The top bar's back arrow, only without the rail (portrait). */
@Composable
fun BackArrow(onBack: () -> Unit) {
    if (LocalRailShown.current) return
    IconButton(onClick = onBack, modifier = Modifier.backArrow()) {
        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
    }
}
