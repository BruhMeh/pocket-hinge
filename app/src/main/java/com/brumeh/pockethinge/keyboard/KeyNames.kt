package com.brumeh.pockethinge.keyboard

import android.content.Context
import com.brumeh.pockethinge.R

/** What TalkBack says for a key drawn as a glyph (⇧, ⌫, ⏎, ⌄, ?123, áé); null: its text says it. */
fun keyName(c: Context, key: Key): String? = when (key) {
    Key.Shift -> c.getString(R.string.kbd_name_shift)
    Key.Back -> c.getString(R.string.kbd_name_delete)
    Key.Enter -> c.getString(R.string.kbd_name_enter)
    Key.Hide -> c.getString(R.string.kbd_name_hide)
    is Key.Layer -> c.getString(
        when (key.to) {
            KbLayer.LETTERS -> R.string.kbd_name_letters
            KbLayer.SYMBOLS -> R.string.kbd_name_symbols
            KbLayer.ACCENTS -> R.string.kbd_name_accents
        },
    )
    else -> null
}
