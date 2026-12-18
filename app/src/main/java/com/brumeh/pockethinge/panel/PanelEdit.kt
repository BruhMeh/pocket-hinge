package com.brumeh.pockethinge.panel

import com.brumeh.pockethinge.keyboard.KbLayer
import com.brumeh.pockethinge.keyboard.Key
import com.brumeh.pockethinge.keyboard.Keys

/** What the Guide tab is editing; NONE is the reading view. */
enum class GuideEditor { NONE, ADD, NOTE, ITEM, LINK }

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

    /** The links with the page kept at the end; null when its URL is already there. */
    fun keep(links: List<com.brumeh.pockethinge.companion.Link>, url: String, title: String?): List<com.brumeh.pockethinge.companion.Link>? =
        if (links.any { it.url == url }) null
        else links + com.brumeh.pockethinge.companion.Link(title?.takeIf { it.isNotBlank() } ?: url.substringAfter("://").trimEnd('/'), url)

    /** While the field holds an address, the letters' "," types "/" (addresses need it, not commas). */
    fun slash(key: Key, address: Boolean): Key = if (address && key == Key.Text(",")) Key.Text("/") else key

    /** "1 of 3 done" counts. */
    fun done(checks: List<com.brumeh.pockethinge.companion.Check>) = checks.count { it.done } to checks.size
}
