package com.brumeh.pockethinge.companion

import android.content.Context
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

/** A game an emulator ran: [key] is "rom:<file name>". */
data class EmuGame(val key: String, val name: String, val pkg: String, val lastSeen: Long)

data class Link(val title: String, val url: String)
data class Check(val text: String, val done: Boolean)

/** The user's own things for one game: guide links, notes and a checklist. Nothing third-party is stored. */
data class GameNotes(val links: List<Link> = emptyList(), val text: String = "", val checks: List<Check> = emptyList()) {
    val count get() = links.size + checks.size + (if (text.isBlank()) 0 else 1)
}

/**
 * The game companion's store and the game in front. An app's own key is "app:<package>"; a game
 * inside an emulator is found from front-end logs and the emulator's history (shell), or the ROM it
 * holds open (root), and keyed by its file name so every source agrees.
 */
class Companion(context: Context, private val shell: ShellManager) {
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

    private var front: String? = null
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

    /** Looks again for the game the app in front runs (an emulator can load another one any time). */
    suspend fun refresh() {
        val pkg = front ?: return
        // A process the helper started may not have looked for its shell yet.
        if (!shell.status.value.hasShell && !shell.refresh().hasShell) return
        val p = shell.readPrivilege
        val out = runCatching { shell.exec(p, GameDetect.READ_COMMAND).output }.getOrDefault("")
        // Someone else's file format: a surprise in it must not take the app down.
        var launch = GameDetect.pick(pkg, frontAt, runCatching { GameDetect.parseAll(out) }.getOrDefault(emptyList()), kept[pkg])
        if (p == Privilege.ROOT) {
            val pid = runCatching { shell.exec(p, "pidof $pkg").output.trim().split(' ').first().toInt() }.getOrNull()
            val rom = pid?.let { runCatching { GameDetect.openRom(shell.exec(p, GameDetect.fdCommand(it)).output) }.getOrNull() }
            if (rom != null && rom != launch?.rom) launch = Launch(GameDetect.nameOf(rom), pkg, rom, System.currentTimeMillis())
        }
        if (front != pkg || launch == null) return
        kept[pkg] = launch
        val g = EmuGame(ROM + launch.key, launch.name, pkg, System.currentTimeMillis())
        saveGame(g)
        _current.value = g
    }

    fun notes(key: String): GameNotes {
        val o = runCatching { JSONObject(prefs.getString(NOTES + key, null) ?: return GameNotes()) }.getOrNull() ?: return GameNotes()
        val links = o.optJSONArray("links") ?: JSONArray()
        val checks = o.optJSONArray("checks") ?: JSONArray()
        return GameNotes(
            (0 until links.length()).map { links.getJSONObject(it).let { l -> Link(l.optString("t"), l.optString("u")) } },
            o.optString("text"),
            (0 until checks.length()).map { checks.getJSONObject(it).let { c -> Check(c.optString("t"), c.optBoolean("d")) } },
        )
    }

    fun save(key: String, n: GameNotes) {
        val o = JSONObject()
            .put("links", JSONArray(n.links.map { JSONObject().put("t", it.title).put("u", it.url) }))
            .put("text", n.text)
            .put("checks", JSONArray(n.checks.map { JSONObject().put("t", it.text).put("d", it.done) }))
        prefs.edit { putString(NOTES + key, o.toString()) }
        _edits.value++
    }

    private fun saveGame(g: EmuGame) {
        val all = runCatching { JSONObject(prefs.getString(GAMES, "{}")!!) }.getOrDefault(JSONObject())
        all.put(g.key, JSONObject().put("name", g.name).put("pkg", g.pkg).put("seen", g.lastSeen))
        prefs.edit { putString(GAMES, all.toString()) }
        _games.value = readGames()
    }

    private fun readGames(): List<EmuGame> {
        val all = runCatching { JSONObject(prefs.getString(GAMES, "{}")!!) }.getOrDefault(JSONObject())
        return all.keys().asSequence().map { k ->
            all.getJSONObject(k).let { EmuGame(k, it.optString("name"), it.optString("pkg"), it.optLong("seen")) }
        }.sortedByDescending { it.lastSeen }.toList()
    }

    companion object {
        const val ROM = "rom:"
        const val APP = "app:"
        private const val GAMES = "games"
        private const val NOTES = "n."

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
