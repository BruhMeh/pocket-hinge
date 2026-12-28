package com.brumeh.pockethinge.ui

import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.runtime.collectAsState
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.clickable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.foundation.text.KeyboardOptions
import kotlinx.coroutines.launch
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onInterceptKeyBeforeSoftKeyboard
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.CompositionLocalProvider
import com.brumeh.pockethinge.ui.theme.ChipRipple
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import com.brumeh.pockethinge.R
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.text.TextStyle
import com.brumeh.pockethinge.ui.theme.WarnColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.ScrollState
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.withFrameNanos

/** Every control is at least this tall: buttons, chips, rows, rail items. */
val ControlHeight = 48.dp

/** Gap between the items of one group; 16 dp between groups. */
val Gap = 8.dp

/** Between two controls that draw the outside ring (chips, buttons): their halos stay apart. */
val FocusGap = 16.dp

/** In an 8 dp column (a SectionCard), the room added above a ring control stacked under another: 16 dp in all. */
val StackPad = FocusGap - 8.dp

/**
 * In an 8 dp column: an empty child, so one more 8 dp gap; what follows a ring control (text or another
 * control) then starts 16 dp below it, clear of its focus halo.
 */
@Composable
fun StackGap() = Spacer(Modifier)

/** A button's focus ring and its 48 dp floor (Material's default is 40). */
fun Modifier.control(radius: Int = 24): Modifier = focusRing(radius).heightIn(min = ControlHeight)

/** A row inside a card: the whole row takes focus; the card's 16 dp padding leaves room for the ring. */
fun Modifier.rowFocus(): Modifier = focusRing(12)

/**
 * A stadium chip, 48 dp tall, with the focus ring. Focus never fills it, so a focused chip never looks
 * chosen: only its label brightens. Chosen shows three cues: the fill, no edge, and the check.
 */
@Composable
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
fun AppChip(selected: Boolean, onClick: () -> Unit, label: String, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    CompositionLocalProvider(LocalRippleConfiguration provides ChipRipple) {
        FilterChip(
            selected = selected,
            onClick = onClick,
            enabled = enabled,
            leadingIcon = if (selected) ({ Icon(Icons.Default.Check, null, Modifier.size(18.dp)) }) else null,
            label = { Text(label, Modifier.fillMaxWidth(), textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            modifier = Modifier.focusRing(24).then(modifier).height(ControlHeight),
            colors = FilterChipDefaults.filterChipColors(
                labelColor = if (focused) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            ),
            shape = CircleShape,
            interactionSource = source,
        )
    }
}

/**
 * One choice out of a few, as equal-width chips. As many per row as fit at [minWidth] each (wider at a larger font size), and
 * the rows balanced (four that fit three a row become two and two), so no label is cut.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> ChoiceChips(options: List<Pair<T, String>>, selected: T?, onSelect: (T) -> Unit, minWidth: Dp = 104.dp, enabled: Boolean = true, start: FocusRequester? = null) {
    if (options.isEmpty()) return
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val least = minWidth * LocalDensity.current.fontScale.coerceAtLeast(1f)
        val fit = ((maxWidth + FocusGap) / (least + FocusGap)).toInt().coerceIn(1, options.size)
        val rows = (options.size + fit - 1) / fit
        val perRow = (options.size + rows - 1) / rows
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(FocusGap),
            verticalArrangement = Arrangement.spacedBy(FocusGap),
            maxItemsInEachRow = perRow,
        ) {
            options.forEach { (value, label) ->
                // [start] names the chosen chip, where the page starts.
                AppChip(selected == value, { onSelect(value) }, label, Modifier.weight(1f).then(if (start != null && selected == value) Modifier.startable(start) else Modifier), enabled)
            }
        }
    }
}

/**
 * Room at the end of every scrolling pane, as tall as the [HintBar] (one bodySmall line and its
 * 4 dp padding): the last card scrolls fully clear of the bar (Battery's Health card stayed under it
 * on the Micro Classic and the Block).
 */
val PaneEnd = 28.dp

/**
 * Fades the foot of a scrolling pane into the background while more follows below: the cue that it
 * scrolls. Goes before `verticalScroll`, so it stays at the viewport's foot. Shorter than the focus
 * margin (FocusMarginSpec, 64 dp), so a focused control never sits in it.
 */
fun Modifier.moreBelowFade(state: ScrollState): Modifier = composed {
    val bg = MaterialTheme.colorScheme.background
    drawWithContent {
        drawContent()
        if (state.canScrollForward) {
            val h = 32.dp.toPx()
            drawRect(
                Brush.verticalGradient(listOf(Color.Transparent, bg), startY = size.height - h, endY = size.height),
                topLeft = Offset(0f, size.height - h),
                size = Size(size.width, h),
            )
        }
    }
}

/** The buttons that work on this screen, at its foot. */
@Composable
fun HintBar(text: String) =
    Text(text, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)

/** A warning: always with its icon, so it never reads as the accent's "set" or "selected". */
@Composable
fun WarnLine(text: String, style: TextStyle = MaterialTheme.typography.bodySmall) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(Icons.Rounded.WarningAmber, null, tint = WarnColor, modifier = Modifier.padding(top = 1.dp).size(18.dp))
        Text(text, style = style, color = WarnColor)
    }
}

/**
 * Two buttons side by side at equal widths, or stacked at full width when either label would not fit on
 * one line in half the row (a long translation). A plain layout: it answers intrinsic measures.
 */
@Composable
private fun SideOrStacked(content: @Composable () -> Unit) {
    Layout(content, Modifier.fillMaxWidth()) { buttons, c ->
        val gap = FocusGap.roundToPx()
        val half = (c.maxWidth - gap) / 2
        val side = buttons.all { it.maxIntrinsicWidth(Constraints.Infinity) <= half }
        val placed = buttons.map { it.measure(Constraints.fixedWidth(if (side) half else c.maxWidth)) }
        val height = if (side) placed.maxOf { it.height } else placed.sumOf { it.height } + gap * (placed.size - 1)
        layout(c.maxWidth, height) {
            var y = 0
            placed.forEachIndexed { i, p ->
                if (side) p.place(i * (half + gap), 0) else { p.place(0, y); y += p.height + gap }
            }
        }
    }
}

/**
 * A text field the D-pad reaches as one control that does not start typing: a focused field starts an input session,
 * which brings any keyboard up (Hinge's own shows its keys for every session), and this field ignores
 * showKeyboardOnFocus. A or a tap goes into the field and asks for the keys; a finger that scrolls the page from the
 * field does not. Up and Down leave it. B while keys show leaves the field (the keys go, the text stays): the ring takes
 * the focus, or in touch mode (after a tap; B keeps it) the focus goes. The next B goes back; with the keys put away
 * (⌄) B goes back at once.
 */
@OptIn(ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun PadTextField(
    value: String,
    onValueChange: (String) -> Unit,
    hint: String,
    singleLine: Boolean,
    minLines: Int = 1,
    modifier: Modifier = Modifier,
) {
    // The field may take the focus: from A, or a finger's down (the field takes it itself on a tap); taken back by a
    // drag, and when the field loses the focus, so the D-pad never enters it.
    var allowed by remember { mutableStateOf(false) }
    var inField by remember { mutableStateOf(false) }
    var ask by remember { mutableIntStateOf(0) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val controls = LocalPageControls.current
    val field = remember { FocusRequester() }
    val outer = remember { FocusRequester() }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val hingeKeys by com.brumeh.pockethinge.keyboard.HingeIme.showing.collectAsState()
    val keysUp = androidx.compose.foundation.layout.WindowInsets.isImeVisible || hingeKeys
    val view = androidx.compose.ui.platform.LocalView.current
    val inputMode = LocalInputModeManager.current
    val leave = {
        when (fieldBack(inputMode.inputMode == InputMode.Touch)) {
            FieldBack.RING -> runCatching { outer.requestFocus() }
            // The ring is a clickable, which refuses the focus in touch mode: the request fell through to the field and
            // Back did nothing. The leave goes first, so no refocus (Android's, or the first key's) can pick the field.
            FieldBack.CLEAR -> { allowed = false; focusManager.clearFocus() }
        }
    }
    BackHandler(enabled = inField && keysUp) { leave() }
    LaunchedEffect(ask) { if (ask > 0) { withFrameNanos { }; runCatching { field.requestFocus() } } }
    Box(
        modifier.fillMaxWidth().focusRing(8).focusRequester(outer)
            .pointerInput(Unit) {
                awaitEachGesture {
                    // Before the field sees the press: its tap may then take the focus.
                    awaitFirstDown(requireUnconsumed = false, pass = androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                    allowed = true
                    waitForUpOrCancellation(androidx.compose.ui.input.pointer.PointerEventPass.Final)
                    // A tap: the field took the focus by now (its focus event comes a frame or two after the up). A drag
                    // never asked for it: the leave goes, so the D-pad cannot enter the field later.
                    scope.launch {
                        withFrameNanos { }
                        withFrameNanos { }
                        if (fieldEntry(inField) == FieldEntry.REVOKE) allowed = false
                    }
                }
            }
            .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) { allowed = true; ask++ },
    ) {
        // The field's own scroll gets no focus margin: a margin a short field cannot give made it ask for the cursor's
        // scroll on every frame, and what it could not use moved the page to its top.
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides NoMarginSpec) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = singleLine,
            minLines = minLines,
            placeholder = { Text(hint) },
            modifier = Modifier.fillMaxWidth().focusRequester(field)
                .focusProperties { canFocus = allowed }
                .onFocusChanged {
                    if (it.isFocused) { inField = true; controls?.keep = field }
                    // Android keeps the keys marked shown after an editor loses the focus: a keyboard switched in later would open by itself.
                    else if (inField) { inField = false; allowed = false; hideKeys(view) }
                }
                // The pad's B, before the keyboard gets it: Gboard keeps the key and does nothing with it, so no Back followed.
                .onInterceptKeyBeforeSoftKeyboard { e ->
                    (keysUp && e.key == Key.ButtonB).also { if (it && e.type == KeyEventType.KeyDown) leave() }
                }
                // Up and Down leave the field (the pad has no other way out); A asks for the keys again (after ⌄). Enter
                // stays the field's: a new line in a note, or the keyboard's action.
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (e.key) {
                        Key.DirectionUp -> focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Up)
                        Key.DirectionDown -> focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Down)
                        Key.DirectionCenter -> { keyboard?.show(); true }
                        else -> false
                    }
                },
        )
        }
    }
}

/** Scrolls only as far as needed to show a request, with no margin: for a text field's own scroll. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
object NoMarginSpec : androidx.compose.foundation.gestures.BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
        marginScroll(offset, size, containerSize, 0f)
}

/** Asks Android to hide the keyboard of [view]'s window, so it is no longer marked shown. */
fun hideKeys(view: android.view.View) {
    view.context.getSystemService(android.view.inputmethod.InputMethodManager::class.java)?.hideSoftInputFromWindow(view.windowToken, 0)
}

/** What B (Back) does in a text field while its keys show: the field's ring takes the focus, or (touch mode) the focus goes. */
enum class FieldBack { RING, CLEAR }

/** [touch]: the window is in touch mode, where the ring (a clickable) cannot take the focus. */
fun fieldBack(touch: Boolean): FieldBack = if (touch) FieldBack.CLEAR else FieldBack.RING

/** What a finger's gesture that began on a text field leaves: the field may keep taking the focus, or not. */
enum class FieldEntry { KEEP, REVOKE }

/** Two frames after a finger's gesture on the field ends: the field keeps its leave if it took the focus ([inField], a tap), else (a drag) it goes. */
fun fieldEntry(inField: Boolean): FieldEntry = if (inField) FieldEntry.KEEP else FieldEntry.REVOKE

/** Frames after a confirm opens in which it takes the focus back from a refocus outside it (about a fifth of a second). */
const val CONFIRM_HOLD_FRAMES = 12

/** A page's own hint bar text, over the usual ones while it is set (the whole report's scroll keys). */
val hintOverride = mutableStateOf<String?>(null)

/** What L1 (-1) and R1 (1) do on a page that takes them (to page through a text) instead of changing the section. */
var pageStep: ((Int) -> Unit)? = null

/** How many [ConfirmBlock]s are open: the hint bar then says that B cancels. */
val openConfirms = mutableIntStateOf(0)

/**
 * A Ghost recorder round runs: Stop keeps the focus, A and B stop it (the hint bar says so), and the page neither
 * scrolls nor walks its sections, so taps on top and the pad can't move the card away.
 */
val roundHold = mutableStateOf(false)

/**
 * While shown, the running round's Stop ([focus] its control, [stop] its action): the first press after a touch goes
 * to it (see [FirstPress]).
 */
@Composable
fun RunningStop(focus: FocusRequester, stop: () -> Unit) {
    val current = androidx.compose.runtime.rememberUpdatedState(stop)
    DisposableEffect(focus) {
        val s = Stop(focus) { current.value() }
        runningStop.value = s
        onDispose { if (runningStop.value === s) runningStop.value = null }
    }
}

/** Buttons that belong together: equal widths, two a row, a lone last one takes the whole row. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ButtonGroup(content: @Composable FlowRowScope.() -> Unit) = FlowRow(
    Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.spacedBy(FocusGap),
    verticalArrangement = Arrangement.spacedBy(FocusGap),
    maxItemsInEachRow = 2,
    content = content,
)

/**
 * One row of cards or tiles: [columns] cells of equal width, every one as tall as the tallest
 * ([cell] gets a modifier with weight and fillMaxHeight); a short last row keeps the column widths.
 * Rows measure intrinsic heights, so cells must not use subcomposition (BoxWithConstraints, lazy lists).
 */
@Composable
fun <T> CardRow(cells: List<T>, columns: Int, cell: @Composable (T, Modifier) -> Unit) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(Gap)) {
        cells.forEach { cell(it, Modifier.weight(1f).fillMaxHeight()) }
        repeat(columns - cells.size) { Spacer(Modifier.weight(1f)) }
    }
}

/**
 * An in-place confirm for an action that loses something with no way back, instead of a dialog (a
 * second window, where the immersive bars flash and focus has to cross over). The button only
 * opens it ([ConfirmTrigger]); the action runs from [ConfirmBlock]. Kept in `remember`, so leaving
 * the section closes it.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
class Confirm {
    var open by mutableStateOf(false)
        private set
    /** Focus goes back to the button that asked once the block closes without acting. */
    internal var refocus = false
    val origin = FocusRequester()
    /** Brings the button that asked into view when focus comes back to it. */
    val originView = BringIntoViewRequester()
    fun ask() { open = true }
    fun cancel() { open = false; refocus = true }
    /** Focus goes back to the button that asked too: the block's own buttons are gone. */
    fun confirm(action: () -> Unit) { open = false; refocus = true; action() }
}

@Composable
fun rememberConfirm() = remember { Confirm() }

/** The button that opens [c]'s confirm; it never runs the action itself. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun ConfirmTrigger(c: Confirm, text: String, enabled: Boolean, modifier: Modifier = Modifier, onAsk: () -> Unit = c::ask) {
    OutlinedButton(onAsk, modifier.control().focusRequester(c.origin).bringIntoViewRequester(c.originView), enabled) { Text(text) }
    LaunchedEffect(Unit) { if (c.refocus) { c.refocus = false; c.origin.focusAfterSwap(c.originView) } }
}

/** The question (amber), what is lost, then the safe choice ([keep], Cancel by default), focused, and the action in the error colour. B keeps. */
@OptIn(ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun ConfirmBlock(c: Confirm, ask: String, detail: String, action: String, onConfirm: () -> Unit, keep: String = stringResource(R.string.cancel)) {
    BackHandler { c.cancel() }
    // While it is open, B cancels it: the hint bar says so.
    DisposableEffect(Unit) {
        openConfirms.intValue++
        onDispose { openConfirms.intValue-- }
    }
    val cancel = remember { FocusRequester() }
    val group = remember { FocusRequester() }
    val keys = androidx.compose.ui.platform.LocalInputModeManager.current
    val openedAt = remember { android.os.SystemClock.uptimeMillis() }
    // The whole block in view, question included: focusing Cancel only brought the buttons in.
    val block = remember { BringIntoViewRequester() }
    val error = MaterialTheme.colorScheme.error
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val size = remember { intArrayOf(0, 0) }
    // The band: moving focus between the buttons keeps the question in view too.
    Column(
        Modifier.fillMaxWidth().bringIntoViewRequester(block).focusBand()
            .onSizeChanged { size[0] = it.width; size[1] = it.height }
            // An open confirm keeps the focus: no direction leaves it. Up or Down with no button that way brings the block's
            // top or foot into view instead, so a long one can be read; a short one, already whole, does not move.
            .onPreviewKeyEvent { e ->
                val up = e.key == androidx.compose.ui.input.key.Key.DirectionUp
                if (!up && e.key != androidx.compose.ui.input.key.Key.DirectionDown) return@onPreviewKeyEvent false
                if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown &&
                    !focusManager.moveFocus(if (up) androidx.compose.ui.focus.FocusDirection.Up else androidx.compose.ui.focus.FocusDirection.Down)
                ) {
                    val h = size[1].toFloat()
                    scope.launch { block.bringIntoView(androidx.compose.ui.geometry.Rect(0f, if (up) 0f else h - 1f, size[0].toFloat(), if (up) 1f else h)) }
                }
                true
            }
            .focusRequester(group)
            .focusProperties { exit = { androidx.compose.ui.focus.FocusRequester.Cancel } }
            .focusGroup(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        WarnLine(ask, MaterialTheme.typography.titleSmall)
        // In full: a narrow column (Debloat's 260 dp side on the DS) cut it after three lines.
        Text(detail, style = MaterialTheme.typography.bodyMedium)
        SideOrStacked {
            OutlinedButton(c::cancel, Modifier.control().focusRequester(cancel)) { Text(keep) }
            OutlinedButton(
                { if (!tapTooSoon(openedAt, android.os.SystemClock.uptimeMillis())) c.confirm(onConfirm) },
                Modifier.control(),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = error),
                border = BorderStroke(1.dp, error),
            ) { Text(action) }
        }
    }
    LaunchedEffect(Unit) {
        // The button that opened the block went with its focus, and Android puts that focus back on the page's first
        // control (a game page's Screen settings), possibly after this request: for a few frames the focus is put back on
        // Cancel whenever it is not inside the block, and the guard counts again from where it lands.
        cancel.placeFocus()
        armClickGuard()
        repeat(CONFIRM_HOLD_FRAMES) {
            withFrameNanos { }
            if (keys.inputMode == androidx.compose.ui.input.InputMode.Keyboard && !group.holdsFocus()) cancel.placeFocus()
        }
        bringIntoViewSettled(block)
    }
}
