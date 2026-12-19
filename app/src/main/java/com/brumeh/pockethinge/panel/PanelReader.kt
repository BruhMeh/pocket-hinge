package com.brumeh.pockethinge.panel

import androidx.compose.foundation.gestures.transformable
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.brumeh.pockethinge.R
import com.brumeh.pockethinge.companion.SavedGuide
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The reader's pane: the text, its sections, or Find with the panel's keys. */
private enum class Pane { TEXT, SECTIONS, FIND }

/**
 * A saved text guide in the panel: a source line, the text in monospace as written (ASCII maps keep
 * their shape at 12 sp), a read-only position mark, and A− · A+ · Find · Sections · Close at the
 * thumbs. Size and place are kept per guide. The panel never takes focus: Find types with the
 * panel's own keys.
 */
@OptIn(kotlinx.coroutines.FlowPreview::class)
@Composable
internal fun TextReader(g: SavedGuide, a: PanelActions, onTop: Boolean = false) {
    val ctx = LocalContext.current
    val lines by produceState<List<String>?>(null, g.id) {
        value = withContext(Dispatchers.IO) { runCatching { a.guideSavedFile(g).readLines() }.getOrDefault(emptyList()) }
    }
    val all = lines
    var size by remember(g.id) { mutableIntStateOf(g.textSize) }
    // On the top screen's wider panel a guide's lines usually fit at 14 sp.
    LaunchedEffect(all, onTop) { if (onTop && all != null) size = GuideText.topSize(all, g.textSize) }
    var pane by remember(g.id) { mutableStateOf(Pane.TEXT) }
    var query by remember(g.id) { mutableStateOf("") }
    // ⌄ hides only the keys, so the hits stay to read; a tap on the field brings the keys back.
    var keysOn by remember(g.id) { mutableStateOf(true) }
    var current by remember(g.id) { mutableIntStateOf(0) }
    val list = rememberLazyListState(g.place.toIntOrNull() ?: 0)
    val scope = rememberCoroutineScope()
    val sections = remember(all) { all?.let(GuideText::sections).orEmpty() }
    val hits by produceState(emptyList<GuideText.Hit>(), all, query) {
        value = withContext(Dispatchers.Default) { all?.let { GuideText.find(it, query) }.orEmpty() }
    }
    val prefs = remember { ctx.getSharedPreferences("guides", android.content.Context.MODE_PRIVATE) }
    // Once: what a bigger size does to fixed-width drawings.
    val wrapNote = remember(size) { size > 12 && !prefs.getBoolean(WRAP_SEEN, false) }
    LaunchedEffect(wrapNote) { if (wrapNote) prefs.edit().putBoolean(WRAP_SEEN, true).apply() }

    fun keep() {
        val total = all?.size ?: return
        val first = list.firstVisibleItemIndex
        // Still at the top: nothing to say on the row yet.
        a.guideKeepPlace(g.id, first, if (first == 0) "" else GuideText.at(sections, first, total), size)
    }
    // The place is kept while reading stops for a moment, and when the reader closes.
    LaunchedEffect(all) {
        if (all == null) return@LaunchedEffect
        snapshotFlow { list.firstVisibleItemIndex }.debounce(1_500).collect { keep() }
    }
    DisposableEffect(g.id) { onDispose { keep() } }
    LaunchedEffect(current, hits) { hits.getOrNull(current)?.let { list.scrollToItem((it.line - 2).coerceAtLeast(0)) } }

    Column(Modifier.fillMaxSize().padding(start = Side, end = Side, top = 48.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (pane == Pane.FIND) {
            Text(stringResource(R.string.reader_find_in, g.title), color = TouchLo, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.weight(1f).height(64.dp).clip(RoundedCornerShape(12.dp)).background(Bg).border(2.dp, Mark, RoundedCornerShape(12.dp))
                        .clickable { keysOn = true }.padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(query + "|", color = TouchHi, fontSize = 16.sp, maxLines = 1, modifier = Modifier.weight(1f))
                    if (query.isNotBlank()) {
                        Text(
                            if (hits.isEmpty()) stringResource(R.string.reader_no_hits) else stringResource(R.string.reader_hit_of, current + 1, hits.size),
                            color = TouchLo, fontSize = 14.sp,
                        )
                    }
                }
                SheetButton(stringResource(R.string.guide_prev), Modifier.width(112.dp), if (hits.isEmpty()) Edge else TouchHi) {
                    if (hits.isNotEmpty()) current = (current - 1 + hits.size) % hits.size
                }
                SheetButton(stringResource(R.string.guide_next), Modifier.width(96.dp), if (hits.isEmpty()) Edge else TouchHi, fill = hits.isNotEmpty()) {
                    if (hits.isNotEmpty()) current = (current + 1) % hits.size
                }
                SheetButton(stringResource(R.string.panel_done), Modifier.width(96.dp)) { pane = Pane.TEXT }
            }
        } else {
            Text(source(g), color = TouchLo, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Tile)) {
            when {
                all == null -> Unit
                pane == Pane.SECTIONS -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    sections.forEach { s ->
                        GuideRow(s.title, null) {
                            pane = Pane.TEXT
                            scope.launch { list.scrollToItem(s.line) }
                        }
                    }
                }
                else -> BoxWithConstraints(Modifier.fillMaxSize()) {
                    val h = maxHeight
                    LazyColumn(Modifier.fillMaxSize().padding(start = 12.dp, end = 16.dp, top = 8.dp, bottom = 8.dp), state = list) {
                        items(all.size) { i ->
                            val line = all[i]
                            val mine = if (pane == Pane.FIND) hits.filter { it.line == i } else emptyList()
                            val text = if (mine.isEmpty()) androidx.compose.ui.text.AnnotatedString(line) else buildAnnotatedString {
                                var at = 0
                                mine.forEach { hit ->
                                    append(line.substring(at, hit.start))
                                    val on = hits.getOrNull(current) == hit
                                    withStyle(SpanStyle(background = if (on) Mark else AccentDim, color = if (on) Bg else OnAccentDim)) {
                                        append(line.substring(hit.start, hit.start + hit.length))
                                    }
                                    at = hit.start + hit.length
                                }
                                append(line.substring(at))
                            }
                            Text(text, color = TouchHi, fontSize = size.sp, lineHeight = (size * 1.35f).sp, fontFamily = FontFamily.Monospace)
                        }
                    }
                    // Read only: where this screenful is in the whole text.
                    val frac = if (all.size <= 1) 0f else list.firstVisibleItemIndex.toFloat() / (all.size - 1)
                    Box(
                        Modifier.align(Alignment.TopEnd).padding(end = 4.dp).offset(y = (h - 32.dp) * frac + 4.dp)
                            .width(4.dp).height(24.dp).clip(RoundedCornerShape(2.dp)).background(Edge),
                    )
                }
            }
        }
        if (pane == Pane.FIND) {
            if (keysOn) PanelKeys(query, onText = { query = it; current = 0 }, onEnter = { if (hits.isNotEmpty()) current = (current + 1) % hits.size }, onDone = { keysOn = false })
            return@Column
        }
        if (wrapNote) Text(stringResource(R.string.reader_wrap_note), color = TouchLo, fontSize = 14.sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SheetButton("A−", Modifier.width(80.dp), if (size > GuideText.SIZES.first()) TouchHi else Edge) {
                size = GuideText.smaller(size)
                keep()
            }
            SheetButton("A+", Modifier.width(80.dp), if (size < GuideText.SIZES.last()) TouchHi else Edge) {
                size = GuideText.bigger(size)
                keep()
            }
            SheetButton(stringResource(R.string.reader_find), Modifier.weight(1f)) { pane = Pane.FIND; keysOn = true }
            if (sections.isNotEmpty()) {
                SheetButton(stringResource(if (pane == Pane.SECTIONS) R.string.reader_text else R.string.reader_sections), Modifier.weight(1f)) {
                    pane = if (pane == Pane.SECTIONS) Pane.TEXT else Pane.SECTIONS
                }
            }
            SheetButton(stringResource(R.string.comp_close), Modifier.weight(1f)) { a.guideRead(null) }
        }
    }
}

/** "<title> · <site> · by <author> · saved <date>": the copy always names where it came from. */
@Composable
private fun source(g: SavedGuide): String {
    val ctx = LocalContext.current
    val site = when (val host = runCatching { java.net.URI(g.url).host }.getOrNull().orEmpty().removePrefix("www.")) {
        "gamefaqs.gamespot.com" -> "GameFAQs"
        else -> host
    }
    val date = android.text.format.DateFormat.getMediumDateFormat(ctx).format(java.util.Date(g.savedAt))
    return listOf(g.title, site, g.author.takeIf { it.isNotBlank() }?.let { stringResource(R.string.reader_by, it) }, stringResource(R.string.guide_saved_on, date))
        .filterNot { it.isNullOrBlank() }.joinToString(" · ")
}

private const val WRAP_SEEN = "wrap_note_seen"

/**
 * A saved map or chart in the panel: it opens where it was left, else fitted; drag moves it and a
 * pinch zooms (up to 8×), with − · + · Fit · Close for one hand, and the zoom in a small label. The
 * view sits inside the panel's 48 dp sides, clear of the edge-Back zones. Big maps are sampled down.
 */
@OptIn(kotlinx.coroutines.FlowPreview::class)
@Composable
internal fun MapViewer(g: SavedGuide, a: PanelActions) {
    val bitmap by produceState<android.graphics.Bitmap?>(null, g.id) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val f = a.guideSavedFile(g)
                val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                android.graphics.BitmapFactory.decodeFile(f.path, bounds)
                val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = GuideMap.sample(bounds.outWidth, bounds.outHeight) }
                android.graphics.BitmapFactory.decodeFile(f.path, opts)
            }.getOrNull()
        }
    }
    val kept = remember(g.id) { GuideMap.place(g.place) }
    var zoom by remember(g.id) { androidx.compose.runtime.mutableFloatStateOf(kept?.zoom ?: 1f) }
    // Offsets as fractions of the view, so the place survives another view size.
    var fx by remember(g.id) { androidx.compose.runtime.mutableFloatStateOf(kept?.x ?: 0f) }
    var fy by remember(g.id) { androidx.compose.runtime.mutableFloatStateOf(kept?.y ?: 0f) }
    LaunchedEffect(g.id) {
        snapshotFlow { GuideMap.Place(zoom, fx, fy) }.debounce(1_000).collect { a.guideKeepMap(g.id, GuideMap.place(it)) }
    }
    DisposableEffect(g.id) { onDispose { a.guideKeepMap(g.id, GuideMap.place(GuideMap.Place(zoom, fx, fy))) } }

    Column(Modifier.fillMaxSize().padding(start = Side, end = Side, top = 48.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(source(g), color = TouchLo, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Tile)) {
            val bm = bitmap ?: return@BoxWithConstraints
            val boxW = constraints.maxWidth.toFloat()
            val boxH = constraints.maxHeight.toFloat()
            val (fitW, fitH) = GuideMap.fit(bm.width, bm.height, boxW, boxH)
            fun clampAll() {
                fx = GuideMap.clamp(fx * boxW, fitW, zoom, boxW) / boxW
                fy = GuideMap.clamp(fy * boxH, fitH, zoom, boxH) / boxH
            }
            val gestures = androidx.compose.foundation.gestures.rememberTransformableState { z, pan, _ ->
                zoom = (zoom * z).coerceIn(1f, GuideMap.MAX_ZOOM)
                fx += pan.x / boxW
                fy += pan.y / boxH
                clampAll()
            }
            androidx.compose.foundation.Image(
                bm.asImageBitmap(), g.title,
                Modifier.fillMaxSize().transformable(gestures).graphicsLayer {
                    scaleX = zoom
                    scaleY = zoom
                    translationX = fx * boxW
                    translationY = fy * boxH
                },
                contentScale = androidx.compose.ui.layout.ContentScale.Fit,
            )
            Text(
                "${(zoom * 100).toInt()} %", color = TouchHi, fontSize = 14.sp,
                modifier = Modifier.align(Alignment.BottomStart).padding(8.dp).clip(RoundedCornerShape(8.dp)).background(Bg).padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SheetButton("−", Modifier.width(96.dp), if (zoom > 1f) TouchHi else Edge) {
                zoom = GuideMap.less(zoom)
                if (zoom == 1f) { fx = 0f; fy = 0f } else { fx /= 2; fy /= 2 }
            }
            SheetButton("+", Modifier.width(96.dp), if (zoom < GuideMap.MAX_ZOOM) TouchHi else Edge) {
                val z = GuideMap.more(zoom)
                fx *= z / zoom
                fy *= z / zoom
                zoom = z
            }
            SheetButton(stringResource(R.string.map_fit), Modifier.weight(1f)) { zoom = 1f; fx = 0f; fy = 0f }
            SheetButton(stringResource(R.string.comp_close), Modifier.weight(1f)) { a.guideRead(null) }
        }
    }
}
