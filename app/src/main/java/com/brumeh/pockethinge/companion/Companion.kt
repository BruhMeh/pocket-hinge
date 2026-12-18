package com.brumeh.pockethinge.companion

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.core.content.edit
import com.brumeh.pockethinge.shell.Privilege
import com.brumeh.pockethinge.shell.ShellManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/** A game an emulator ran: [key] is "rom:<file name>", the only thing kept from any log. */
data class EmuGame(val key: String, val pkg: String, val lastSeen: Long) {
    val name get() = GameDetect.nameOf(key.removePrefix(Companion.ROM))
}

/**
 * A file that names the game started, for reading without the shell through a folder the user
 * granted: [bytes] from its end (logs) or its start (RetroArch's history lists the newest first).
 */
enum class Source(val section: String, val file: String, val fromEnd: Boolean, val bytes: Int) {
    ESDE("ESDE", "logs/es_log.txt", true, 16_384),
    COCOON("COCOON", "launch_debug.log", true, 6_000),
    RETROARCH("RA", "playlists/builtin/content_history.lpl", false, 1_500),
}

data class Link(val title: String, val url: String)
data class Check(val text: String, val done: Boolean)

/** One of the user's own files, kept as a link (with read permission), never copied. */
data class FileRef(val name: String, val uri: String, val mime: String) {
    /** How the panel shows it: drawn there (PDF, image, text) or opened on the top screen. */
    val kind get() = FileKind.of(mime)
}

enum class FileKind {
    PDF, IMAGE, TEXT, OTHER;

    companion object {
        fun of(mime: String) = when {
            mime == "application/pdf" -> PDF
            mime.startsWith("image/") -> IMAGE
            mime.startsWith("text/") -> TEXT
            else -> OTHER
        }
    }
}

/** The user's own things for one game: guide links, notes, a checklist and files. Nothing third-party is stored. */
data class GameNotes(
    val links: List<Link> = emptyList(),
    val text: String = "",
    val checks: List<Check> = emptyList(),
    val files: List<FileRef> = emptyList(),
) {
    val count get() = links.size + checks.size + files.size + (if (text.isBlank()) 0 else 1)
}

/**
 * The game companion's store and the game in front. An app's own key is "app:<package>"; a game
 * inside an emulator is found from front-end logs and the emulator's history (shell), or the ROM it
 * holds open (root), and keyed by its file name so every source agrees.
 */
class Companion(private val context: Context, private val shell: ShellManager) {
    private val prefs = context.getSharedPreferences("companion", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _games = MutableStateFlow(readGames())
    /** Games seen inside emulators, newest first. */
    val games: StateFlow<List<EmuGame>> = _games.asStateFlow()

    private val _current = MutableStateFlow<EmuGame?>(null)
    /** The emulator game on the top screen now, when one was found. */
    val current: StateFlow<EmuGame?> = _current.asStateFlow()

    private val _edits = MutableStateFlow(0)
    /** Bumps on every change to anyone's notes, so open views re-read. */
    val edits: StateFlow<Int> = _edits.asStateFlow()

    private val _grants = MutableStateFlow(readGrants())
    /** Without the shell: the folder the user granted for each source. */
    val grants: StateFlow<Map<Source, Uri>> = _grants.asStateFlow()

    private var front: String? = null
    /** The app last in front of the top screen (Hinge itself never counts). */
    val frontPkg get() = front
    private var frontAt = 0L
    private var lastRead = 0L
    private val kept = mutableMapOf<String, Launch>()

    /** From the helper: [pkg] came to the front of the top screen. */
    fun onFront(pkg: String) {
        val now = System.currentTimeMillis()
        if (pkg != front) { front = pkg; frontAt = now; _current.value = null }
        // An app sends a burst of window events; one read covers them.
        else if (now - lastRead < 3_000) return
        lastRead = now
        scope.launch { refresh() }
    }

    /** Something that isn't a game (home, the launcher) is in front: nothing is playing now. */
    fun onLeft() {
        front = null
        _current.value = null
    }

    /**
     * Looks again for the game the app in front runs (an emulator can load another one any time).
     * [top]: the app another part of Hinge sees on top, for when the helper's event was missed.
     */
    suspend fun refresh(top: String? = null) {
        if (top != null && top != front) { front = top; frontAt = System.currentTimeMillis(); _current.value = null }
        val pkg = front ?: return
        // A process the helper started may not have looked for its shell yet.
        val hasShell = shell.status.value.hasShell || runCatching { shell.refresh().hasShell }.getOrDefault(false)
        val p = shell.readPrivilege
        val out = if (hasShell) runCatching { shell.exec(p, GameDetect.READ_COMMAND).output }.getOrDefault("") else readGranted()
        // Someone else's file format: a surprise in it must not take the app down.
        var launch = GameDetect.pick(pkg, frontAt, runCatching { GameDetect.parseAll(out) }.getOrDefault(emptyList()), kept[pkg])
        if (hasShell && p == Privilege.ROOT) {
            val pid = runCatching { shell.exec(p, "pidof $pkg").output.trim().split(' ').first().toInt() }.getOrNull()
            val rom = pid?.let { runCatching { GameDetect.openRom(shell.exec(p, GameDetect.fdCommand(it)).output) }.getOrNull() }
            if (rom != null && rom != launch?.rom) launch = Launch(GameDetect.nameOf(rom), pkg, rom, System.currentTimeMillis())
        }
        if (front != pkg || launch == null) return
        kept[pkg] = launch
        val g = EmuGame(ROM + launch.key, pkg, System.currentTimeMillis())
        saveGame(g)
        _current.value = g
    }

    fun notes(key: String): GameNotes {
        val o = runCatching { JSONObject(prefs.getString(NOTES + key, null) ?: return GameNotes()) }.getOrNull() ?: return GameNotes()
        val links = o.optJSONArray("links") ?: JSONArray()
        val checks = o.optJSONArray("checks") ?: JSONArray()
        val files = o.optJSONArray("files") ?: JSONArray()
        return GameNotes(
            (0 until links.length()).map { links.getJSONObject(it).let { l -> Link(l.optString("t"), l.optString("u")) } },
            o.optString("text"),
            (0 until checks.length()).map { checks.getJSONObject(it).let { c -> Check(c.optString("t"), c.optBoolean("d")) } },
            (0 until files.length()).map { files.getJSONObject(it).let { f -> FileRef(f.optString("n"), f.optString("u"), f.optString("m")) } },
        )
    }

    fun save(key: String, n: GameNotes) {
        val o = JSONObject()
            .put("links", JSONArray(n.links.map { JSONObject().put("t", it.title).put("u", it.url) }))
            .put("text", n.text)
            .put("checks", JSONArray(n.checks.map { JSONObject().put("t", it.text).put("d", it.done) }))
            .put("files", JSONArray(n.files.map { JSONObject().put("n", it.name).put("u", it.uri).put("m", it.mime) }))
        prefs.edit { putString(NOTES + key, o.toString()) }
        _edits.value++
    }

    private fun saveGame(g: EmuGame) {
        val all = runCatching { JSONObject(prefs.getString(GAMES, "{}")!!) }.getOrDefault(JSONObject())
        all.put(g.key, JSONObject().put("pkg", g.pkg).put("seen", g.lastSeen))
        prefs.edit { putString(GAMES, all.toString()) }
        _games.value = readGames()
    }

    private fun readGames(): List<EmuGame> {
        val all = runCatching { JSONObject(prefs.getString(GAMES, "{}")!!) }.getOrDefault(JSONObject())
        // A BIOS once taken for the game by an older build stays out of the list.
        return all.keys().asSequence().filterNot { it.startsWith(ROM) && GameDetect.isFirmware(it.removePrefix(ROM)) }.map { k ->
            all.getJSONObject(k).let { EmuGame(k, it.optString("pkg"), it.optLong("seen")) }
        }.sortedByDescending { it.lastSeen }.toList()
    }

    /** The user picked [uri] for [key]: read permission kept across restarts, the file itself left where it is. */
    fun addFile(key: String, uri: Uri) {
        val r = context.contentResolver
        runCatching { r.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        val name = runCatching {
            r.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull() ?: uri.lastPathSegment.orEmpty()
        val n = notes(key)
        if (n.files.none { it.uri == uri.toString() }) save(key, n.copy(files = n.files + FileRef(name, uri.toString(), r.getType(uri) ?: "")))
    }

    private val _guidesFolder = MutableStateFlow(prefs.getString(GUIDES, null))

    /** The folder the panel's Add › File lists (a read grant on the tree), chosen once on the top screen. */
    val guidesFolder: StateFlow<String?> = _guidesFolder.asStateFlow()

    // shortcut: a folder picked before keeps its grant, so files games list from it stay readable; grants
    // pile up one per folder change, release them when no game lists a file under that tree if it matters.
    fun setGuidesFolder(tree: Uri) {
        runCatching { context.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        prefs.edit { putString(GUIDES, tree.toString()) }
        _guidesFolder.value = tree.toString()
    }

    /** The guides folder's PDF, image and text files (top level only), by name, with their sizes. */
    fun guideFiles(): List<Pair<FileRef, Long>> {
        val tree = _guidesFolder.value?.let(Uri::parse) ?: return emptyList()
        val children = android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(tree, android.provider.DocumentsContract.getTreeDocumentId(tree))
        val cols = arrayOf(
            android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE,
            android.provider.DocumentsContract.Document.COLUMN_SIZE,
        )
        return runCatching {
            context.contentResolver.query(children, cols, null, null, null)?.use { c ->
                buildList {
                    while (c.moveToNext()) {
                        val mime = c.getString(2).orEmpty()
                        if (!listable(mime)) continue
                        val uri = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0))
                        add(FileRef(c.getString(1).orEmpty(), uri.toString(), mime) to c.getLong(3))
                    }
                }.sortedBy { it.first.name.lowercase() }
            }
        }.getOrNull().orEmpty()
    }

    /** A file from the guides folder added to [key] (readable through the folder's grant). */
    fun addFolderFile(key: String, f: FileRef) {
        val n = notes(key)
        if (n.files.none { it.uri == f.uri }) save(key, n.copy(files = n.files + f))
    }

    /** Takes [f] off [key]; the read permission goes too when no other game lists the file. */
    fun removeFile(key: String, f: FileRef) {
        val n = notes(key)
        save(key, n.copy(files = n.files.filter { it.uri != f.uri }))
        val elsewhere = prefs.all.keys.any { k -> k.startsWith(NOTES) && notes(k.removePrefix(NOTES)).files.any { it.uri == f.uri } }
        if (!elsewhere) runCatching { context.contentResolver.releasePersistableUriPermission(Uri.parse(f.uri), Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }

    /** Opens [f] with the viewer the user has, on the top screen; false when nothing can open it. */
    fun openOnTop(f: FileRef): Boolean = runCatching {
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(f.uri), f.mime.ifEmpty { "*/*" })
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(i, android.app.ActivityOptions.makeBasic().setLaunchDisplayId(0).toBundle())
        true
    }.getOrDefault(false)

    /** The user picked [tree] for [s]: kept across restarts, the folder picked before let go. */
    fun grant(s: Source, tree: Uri) {
        val r = context.contentResolver
        runCatching { r.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        _grants.value[s]?.takeIf { it != tree }?.let { old -> runCatching { r.releasePersistableUriPermission(old, Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
        prefs.edit { putString(GRANT + s.name, tree.toString()) }
        _grants.value = readGrants()
    }

    /** Whether the granted folder for [s] holds its file (the user may have picked another folder). */
    fun found(s: Source) = read(s) != null

    private fun readGrants() = Source.entries.mapNotNull { s -> prefs.getString(GRANT + s.name, null)?.let { s to Uri.parse(it) } }.toMap()

    /** The file of [s] in its granted folder: only the part that names the latest launch. */
    private fun read(s: Source): String? = runCatching {
        val tree = _grants.value[s] ?: return null
        val doc = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree) + "/" + s.file)
        context.contentResolver.openFileDescriptor(doc, "r")!!.use { pfd ->
            java.io.FileInputStream(pfd.fileDescriptor).use { ins ->
                if (s.fromEnd && pfd.statSize > s.bytes) ins.channel.position(pfd.statSize - s.bytes)
                val buf = ByteArray(s.bytes)
                var n = 0
                while (n < buf.size) { val r = ins.read(buf, n, buf.size - n); if (r < 0) break; n += r }
                val text = String(buf, 0, n)
                if (s != Source.RETROARCH) return@use text
                val at = context.contentResolver.query(doc, arrayOf(DocumentsContract.Document.COLUMN_LAST_MODIFIED), null, null, null)
                    ?.use { c -> if (c.moveToFirst()) c.getLong(0) / 1000 else 0 } ?: 0
                "$at\n$text"
            }
        }
    }.getOrNull()

    /** The same sections as the shell's read, from the granted folders. */
    private fun readGranted() = buildString {
        for (s in _grants.value.keys) {
            val text = read(s) ?: continue
            // RetroArch's text starts with its change time, which goes on the section line.
            append("@@").append(s.section).append(if (s == Source.RETROARCH) " " else "\n").append(text).append('\n')
        }
    }

    companion object {
        const val ROM = "rom:"
        const val APP = "app:"
        private const val GAMES = "games"
        private const val NOTES = "n."
        private const val GRANT = "grant."
        private const val GUIDES = "guides_folder"

        /** The guides folder lists what the panel can draw: PDF, image and text. */
        fun listable(mime: String) = FileKind.of(mime) != FileKind.OTHER

        /** "primary:Download/Guides" → "Download/Guides": the folder as the user picked it. */
        fun folderLabel(treeDocId: String) = treeDocId.substringAfter(':').ifEmpty { treeDocId }

        /** A search on GameFAQs for [name]: a link the user keeps, nothing fetched or stored by us. */
        fun gameFaqsSearch(name: String) = Link(
            "GameFAQs: $name",
            "https://gamefaqs.gamespot.com/search?game=" + java.net.URLEncoder.encode(name, "UTF-8"),
        )

        /** What the user typed as a link: https added when no scheme; null when it can't be a web address. */
        fun linkUrl(typed: String): String? {
            val t = typed.trim()
            if (t.isEmpty() || ' ' in t) return null
            val u = if (t.startsWith("http://") || t.startsWith("https://")) t else "https://$t"
            return u.takeIf { runCatching { java.net.URI(it).host?.contains('.') == true }.getOrDefault(false) }
        }
    }
}
