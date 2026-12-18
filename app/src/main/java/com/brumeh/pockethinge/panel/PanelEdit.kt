package com.brumeh.pockethinge.panel

import com.brumeh.pockethinge.keyboard.KbLayer
import com.brumeh.pockethinge.keyboard.Key
import com.brumeh.pockethinge.keyboard.Keys

/** What the Guide tab is editing; NONE is the reading view. */
enum class GuideEditor { NONE, ADD, NOTE, ITEM, LINK, FILE, EDIT, RENAME }

/** One row in Edit: a guide link, a file, a checklist item or a saved guide, by position and the text shown. */
data class GuideTarget(val part: Part, val index: Int, val text: String) {
    enum class Part { LINK, FILE, CHECK, SAVED }
}

/**
 * Typing with the panel's own keys into the panel's own field: the panel window never takes focus,
 * so no input method can type there. Append only: the caret stays at the end. Pure, checked in tests.
 */
object PanelEdit {
    data class KeyState(val layer: KbLayer = KbLayer.LETTERS, val shift: Boolean = false)

    enum class Action { NONE, ENTER, DONE }

    data class Result(val text: String, val keys: KeyState, val action: Action = Action.NONE)

    fun press(text: String, keys: KeyState, key: Key): Result = when (key) {
        is Key.Text -> Result(text + Keys.typed(key.s, keys.shift && keys.layer != KbLayer.SYMBOLS), keys.copy(shift = false))
        Key.Space -> Result("$text ", keys)
        Key.Back -> Result(if (text.isEmpty()) text else text.substring(0, text.offsetByCodePoints(text.length, -1)), keys)
        Key.Shift -> Result(text, keys.copy(shift = !keys.shift))
        is Key.Layer -> Result(text, keys.copy(layer = key.to))
        Key.Enter -> Result(text, keys, Action.ENTER)
        Key.Hide -> Result(text, keys, Action.DONE)
    }

    /** The guide field: a web address is added as it is; anything else is searched on GameFAQs. */
    fun isAddress(text: String) = com.brumeh.pockethinge.companion.Companion.linkUrl(text) != null

    /** A typed address as the top screen adds it: the URL, titled without its scheme. */
    fun typedLink(text: String): com.brumeh.pockethinge.companion.Link? =
        com.brumeh.pockethinge.companion.Companion.linkUrl(text)?.let { com.brumeh.pockethinge.companion.Link(it.substringAfter("://").trimEnd('/'), it) }

    /** While the field holds an address, the letters' "," types "/" (addresses need it, not commas). */
    fun slash(key: Key, address: Boolean): Key = if (address && key == Key.Text(",")) Key.Text("/") else key

    private fun texts(n: com.brumeh.pockethinge.companion.GameNotes, p: GuideTarget.Part) = when (p) {
        GuideTarget.Part.LINK -> n.links.map { it.title }
        GuideTarget.Part.FILE -> n.files.map { it.name }
        GuideTarget.Part.CHECK -> n.checks.map { it.text }
        // Saved guides live in their own store (SavedGuides), not in the notes.
        GuideTarget.Part.SAVED -> emptyList()
    }

    /**
     * Where [t] is in [n] now: its own place when the text still matches, else the first row with its
     * text (the top screen may have changed the list meanwhile); -1 when it is gone.
     */
    fun find(n: com.brumeh.pockethinge.companion.GameNotes, t: GuideTarget): Int =
        texts(n, t.part).let { l -> if (l.getOrNull(t.index) == t.text) t.index else l.indexOf(t.text) }

    fun remove(n: com.brumeh.pockethinge.companion.GameNotes, t: GuideTarget): com.brumeh.pockethinge.companion.GameNotes {
        val i = find(n, t).takeIf { it >= 0 } ?: return n
        fun <T> List<T>.without() = filterIndexed { j, _ -> j != i }
        return when (t.part) {
            GuideTarget.Part.LINK -> n.copy(links = n.links.without())
            GuideTarget.Part.FILE -> n.copy(files = n.files.without())
            GuideTarget.Part.CHECK -> n.copy(checks = n.checks.without())
            GuideTarget.Part.SAVED -> n
        }
    }

    /** [t]'s text changed to [text]; an empty text changes nothing. */
    fun rename(n: com.brumeh.pockethinge.companion.GameNotes, t: GuideTarget, text: String): com.brumeh.pockethinge.companion.GameNotes {
        val new = text.trim().ifEmpty { return n }
        val i = find(n, t).takeIf { it >= 0 } ?: return n
        return when (t.part) {
            GuideTarget.Part.LINK -> n.copy(links = n.links.mapIndexed { j, l -> if (j == i) l.copy(title = new) else l })
            GuideTarget.Part.FILE -> n.copy(files = n.files.mapIndexed { j, f -> if (j == i) f.copy(name = new) else f })
            GuideTarget.Part.CHECK -> n.copy(checks = n.checks.mapIndexed { j, c -> if (j == i) c.copy(text = new) else c })
            GuideTarget.Part.SAVED -> n
        }
    }

    /** "1 of 3 done" counts. */
    fun done(checks: List<com.brumeh.pockethinge.companion.Check>) = checks.count { it.done } to checks.size
}
