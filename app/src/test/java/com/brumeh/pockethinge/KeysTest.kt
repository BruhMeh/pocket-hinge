package com.brumeh.pockethinge

import com.brumeh.pockethinge.keyboard.ImeSettings
import com.brumeh.pockethinge.keyboard.Key
import com.brumeh.pockethinge.keyboard.KbLang
import com.brumeh.pockethinge.keyboard.KbLayer
import com.brumeh.pockethinge.keyboard.Keys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeysTest {
    @Test
    fun eachLanguageHasItsLetterAndAccents() {
        assertEquals(Key.Text("ç"), Keys.rows(KbLayer.LETTERS, KbLang.PT)[1].last())
        assertEquals(Key.Text("ñ"), Keys.rows(KbLayer.LETTERS, KbLang.ES)[1].last())
        assertEquals(Key.Text("l"), Keys.rows(KbLayer.LETTERS, KbLang.EN)[1].last())
        assertTrue(Keys.accents(KbLang.PT).containsAll(listOf("ã", "õ", "ç", "ê")))
        assertTrue(Keys.accents(KbLang.ES).containsAll(listOf("ñ", "¿", "¡", "ü")))
        // English gets every accent of the other two.
        assertTrue(Keys.accents(KbLang.EN).containsAll(Keys.accents(KbLang.PT) + Keys.accents(KbLang.ES)))
    }

    @Test
    fun everyLayerCanTypeDeleteAndLeave() {
        KbLayer.entries.forEach { layer ->
            val keys = Keys.rows(layer, KbLang.PT).flatten()
            assertTrue(layer.name, keys.contains(Key.Back) && keys.contains(Key.Enter) && keys.contains(Key.Hide) && keys.contains(Key.Space))
            assertTrue(layer.name, keys.any { it is Key.Layer })
            // At most 10 keys a row: 1024 px wide, keys at least 48 dp.
            assertTrue(layer.name, Keys.rows(layer, KbLang.EN).all { it.size <= 10 })
        }
    }

    @Test
    fun shiftUppercasesLettersAndAccents() {
        assertEquals("Ç", Keys.typed("ç", shift = true))
        assertEquals("Ñ", Keys.typed("ñ", shift = true))
        assertEquals("¿", Keys.typed("¿", shift = true))
        assertEquals("a", Keys.typed("a", shift = false))
    }

    @Test
    fun imeListKeepsTheOthers() {
        val gboard = "com.google.android.inputmethod.latin/com.android.inputmethod.latin.LatinIME;-921088104"
        val ours = "com.brumeh.pockethinge/.keyboard.HingeIme"
        val list = ImeSettings.append(gboard, ours)
        assertEquals("$gboard:$ours", list)
        assertEquals(list, ImeSettings.append(list, ours))
        assertTrue(ImeSettings.has(gboard, "com.google.android.inputmethod.latin/com.android.inputmethod.latin.LatinIME"))
        assertFalse(ImeSettings.has(gboard, ours))
    }

    @Test
    fun ledgerValueWritesTheFourKeysBackQuoted() {
        val v = ImeSettings.value("a/.X;1:b/.Y", "a/.X", "1891618174", "a/.X;1891618174")
        assertEquals(listOf("a/.X;1:b/.Y", "a/.X", "1891618174", "a/.X;1891618174"), ImeSettings.parts(v))
        // The ';' in the lists would end the shell command unquoted; the subtype goes after the switch.
        assertEquals(
            "settings put secure enabled_input_methods 'a/.X;1:b/.Y'; settings put secure default_input_method 'a/.X'; sleep 1; " +
                "settings put secure selected_input_method_subtype '1891618174'; settings put secure input_methods_subtype_history 'a/.X;1891618174'",
            ImeSettings.command(v) { "'$it'" },
        )
        assertTrue(ImeSettings.command("|||") { it }.startsWith("settings delete secure enabled_input_methods; settings delete secure default_input_method"))
    }
}
