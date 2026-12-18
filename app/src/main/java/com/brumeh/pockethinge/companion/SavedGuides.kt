package com.brumeh.pockethinge.companion

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder

enum class SavedKind { TEXT, IMAGE }

/**
 * A guide page the user saved from the panel, for reading offline: a text file (the guide as
 * written) or an image (a map or chart). [pages]: the page URLs saved into it, in order.
 * [place]: the first line in view (text) or the zoom and centre (image), as the reader keeps it.
 */
data class SavedGuide(
    val id: String,
    val title: String,
    val author: String,
    val url: String,
    val pages: List<String>,
    val kind: SavedKind,
    val file: String,
    val bytes: Long,
    val savedAt: Long,
    val place: String = "",
    val textSize: Int = 12,
    /** Where reading stopped, as the Guide tab says it: a section's title or "86 %". */
    val at: String = "",
)

/** What Save guide does on the page in view. */
sealed interface SaveState {
    data object New : SaveState
    /** The guide is saved; this page is not yet: it goes in as page [n]. */
    data class More(val guide: SavedGuide, val n: Int) : SaveState
    data object Saved : SaveState
}

/** The rules of saving, pure and checked in tests. */
object GuideSave {
    /**
     * The guide a page belongs to: a GameFAQs guide's pages share `/faqs/<id>`; anything else is
     * its own guide (the address without query and fragment).
     */
    fun base(url: String): String {
        val clean = url.substringBefore('#')
        Regex("""^(https?://[^/]+/.*?/faqs/\d+)""").find(clean)?.let { return it.groupValues[1] }
        return clean.substringBefore('?').trimEnd('/')
    }

    fun state(saved: List<SavedGuide>, url: String): SaveState {
        val g = saved.firstOrNull { it.kind == SavedKind.TEXT && base(it.url) == base(url) }
            ?: return if (saved.any { it.url == url }) SaveState.Saved else SaveState.New
        return if (g.pages.contains(url)) SaveState.Saved else SaveState.More(g, g.pages.size + 1)
    }

    /** An HTML guide's first line: who wrote it and where it is, so the copy always names its source. */
    fun sourceLine(title: String, author: String, url: String) =
        listOf(title.trim(), author.trim().takeIf { it.isNotEmpty() }?.let { "by $it" }, url).filterNotNull().filter { it.isNotEmpty() }.joinToString(" · ")

    /** A later page goes after the earlier ones, with its address between them. */
    fun appended(old: String, page: String, url: String) = old.trimEnd('\n') + "\n\n==== " + url + " ====\n\n" + page

    /** A file name safe on any file system, readable when it can be. */
    fun dirName(key: String): String = URLEncoder.encode(key, "UTF-8").replace("*", "%2A")
}

/**
 * Saved guides, per game, in app-private storage (`files/guides/<game>/`): a file per guide and
 * one `index.json`. Left out of backup and device transfer; never shared or exported. Only the
 * user's own tap on Save guide writes here.
 */
class SavedGuides(context: Context) {
    private val root = File(context.filesDir, "guides")

    private val _edits = MutableStateFlow(0)
    /** Bumps on every change, so open views re-read. */
    val edits: StateFlow<Int> = _edits.asStateFlow()

    private fun dir(key: String) = File(root, GuideSave.dirName(key))
    fun file(key: String, g: SavedGuide) = File(dir(key), g.file)

    fun list(key: String): List<SavedGuide> = runCatching {
        val a = JSONArray(File(dir(key), INDEX).readText())
        (0 until a.length()).map { i ->
            a.getJSONObject(i).let { o ->
                SavedGuide(
                    o.getString("id"), o.optString("title"), o.optString("author"), o.optString("url"),
                    o.optJSONArray("pages")?.let { p -> (0 until p.length()).map(p::getString) } ?: emptyList(),
                    runCatching { SavedKind.valueOf(o.optString("kind")) }.getOrDefault(SavedKind.TEXT),
                    o.getString("file"), o.optLong("bytes"), o.optLong("saved"), o.optString("place"), o.optInt("size", 12),
                    o.optString("at"),
                )
            }
        }
    }.getOrDefault(emptyList())

    private fun write(key: String, all: List<SavedGuide>) {
        val d = dir(key).apply { mkdirs() }
        val a = JSONArray(
            all.map {
                JSONObject().put("id", it.id).put("title", it.title).put("author", it.author).put("url", it.url)
                    .put("pages", JSONArray(it.pages)).put("kind", it.kind.name).put("file", it.file).put("bytes", it.bytes)
                    .put("saved", it.savedAt).put("place", it.place).put("size", it.textSize).put("at", it.at)
            },
        )
        File(d, "$INDEX.tmp").apply { writeText(a.toString()) }.renameTo(File(d, INDEX))
        _edits.value++
    }

    /** A text page: a new guide, or the next page of one already saved. */
    @Synchronized
    fun saveText(key: String, url: String, title: String, author: String, text: String): SavedGuide {
        val all = list(key)
        return when (val s = GuideSave.state(all, url)) {
            SaveState.Saved -> all.first { GuideSave.base(it.url) == GuideSave.base(url) || it.url == url }
            is SaveState.More -> {
                val f = file(key, s.guide)
                f.writeText(GuideSave.appended(f.readText(), text, url))
                val g = s.guide.copy(pages = s.guide.pages + url, bytes = f.length())
                write(key, all.map { if (it.id == g.id) g else it })
                g
            }
            SaveState.New -> {
                val id = newId()
                val f = File(dir(key).apply { mkdirs() }, "$id.txt").apply { writeText(text) }
                val g = SavedGuide(id, title, author, url, listOf(url), SavedKind.TEXT, f.name, f.length(), System.currentTimeMillis())
                write(key, all + g)
                g
            }
        }
    }

    /** A map or chart: the image bytes as served. */
    @Synchronized
    fun saveImage(key: String, url: String, title: String, author: String, bytes: ByteArray, ext: String): SavedGuide {
        val all = list(key)
        all.firstOrNull { it.url == url }?.let { return it }
        val id = newId()
        val f = File(dir(key).apply { mkdirs() }, "$id.$ext").apply { writeBytes(bytes) }
        val g = SavedGuide(id, title, author, url, listOf(url), SavedKind.IMAGE, f.name, f.length(), System.currentTimeMillis())
        write(key, all + g)
        return g
    }

    @Synchronized
    fun remove(key: String, id: String) {
        val all = list(key)
        all.firstOrNull { it.id == id }?.let { file(key, it).delete() }
        write(key, all.filterNot { it.id == id })
    }

    @Synchronized
    fun update(key: String, id: String, change: (SavedGuide) -> SavedGuide) {
        val all = list(key)
        if (all.none { it.id == id }) return
        write(key, all.map { if (it.id == id) change(it) else it })
    }

    private fun newId() = System.currentTimeMillis().toString(36)

    private companion object {
        const val INDEX = "index.json"
    }
}
