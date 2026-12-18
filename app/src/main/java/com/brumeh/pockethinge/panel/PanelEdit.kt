package com.brumeh.pockethinge.panel

import com.brumeh.pockethinge.keyboard.KbLayer
import com.brumeh.pockethinge.keyboard.Key
import com.brumeh.pockethinge.keyboard.Keys

/** What the Guide tab is editing; NONE is the reading view. */
enum class GuideEditor { NONE, ADD, NOTE, ITEM }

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

    /** "1 of 3 done" counts. */
    fun done(checks: List<com.brumeh.pockethinge.companion.Check>) = checks.count { it.done } to checks.size
}
