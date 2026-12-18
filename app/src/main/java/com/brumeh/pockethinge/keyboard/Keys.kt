package com.brumeh.pockethinge.keyboard

/** The keyboard's language: which extra letter sits on the home row and which accents it offers. */
enum class KbLang {
    EN, PT, ES;

    companion object {
        /** The device's language when it is one of these, else English. */
        fun default(language: String = java.util.Locale.getDefault().language) = when (language) {
            "pt" -> PT
            "es" -> ES
            else -> EN
        }
    }
}

enum class KbLayer { LETTERS, SYMBOLS, ACCENTS }

sealed interface Key {
    data class Text(val s: String) : Key
    data class Layer(val to: KbLayer) : Key
    data object Shift : Key
    data object Back : Key
    data object Enter : Key
    data object Space : Key
    /** Hides the keys until the next text field. */
    data object Hide : Key
}

/** The layouts, pure so they are checked in tests. */
object Keys {
    private fun texts(s: String) = s.split(' ').map { Key.Text(it) }

    fun accents(lang: KbLang): List<String> = when (lang) {
        KbLang.PT -> "á à â ã é ê í ó ô õ ú ü ç".split(' ')
        KbLang.ES -> "á é í ó ú ü ñ ¿ ¡".split(' ')
        KbLang.EN -> "á à â ã é ê í ó ô õ ú ü ç ñ ¿ ¡".split(' ')
    }

    fun rows(layer: KbLayer, lang: KbLang): List<List<Key>> = when (layer) {
        KbLayer.LETTERS -> listOf(
            texts("q w e r t y u i o p"),
            texts("a s d f g h j k l") + when (lang) {
                KbLang.PT -> listOf(Key.Text("ç"))
                KbLang.ES -> listOf(Key.Text("ñ"))
                KbLang.EN -> emptyList()
            },
            listOf(Key.Shift) + texts("z x c v b n m") + Key.Back,
            listOf(Key.Layer(KbLayer.SYMBOLS), Key.Layer(KbLayer.ACCENTS), Key.Text(","), Key.Space, Key.Text("."), Key.Hide, Key.Enter),
        )
        KbLayer.SYMBOLS -> listOf(
            texts("1 2 3 4 5 6 7 8 9 0"),
            texts("@ # $ % & - + ( ) /"),
            texts("* \" ' : ; ! ? _") + Key.Back,
            listOf(Key.Layer(KbLayer.LETTERS), Key.Layer(KbLayer.ACCENTS), Key.Text(","), Key.Space, Key.Text("."), Key.Hide, Key.Enter),
        )
        KbLayer.ACCENTS -> accents(lang).map { Key.Text(it) }.chunked(10) +
            listOf(listOf(Key.Shift, Key.Layer(KbLayer.LETTERS), Key.Space, Key.Back, Key.Hide, Key.Enter))
    }

    /** What a text key types: letters in upper case while Shift is on (¿ and ¡ have none). */
    fun typed(s: String, shift: Boolean) = if (shift) s.uppercase() else s
}

/**
 * Android's keyboard settings: `enabled_input_methods` is a ':' list of IME ids, each optionally
 * followed by ";subtype" hashes; `default_input_method` is the one in use; the selected subtype (the
 * keyboard's language) and the subtype history change with it, so all four are kept and put back.
 */
object ImeSettings {
    const val ENABLED = "enabled_input_methods"
    const val DEFAULT = "default_input_method"
    const val SUBTYPE = "selected_input_method_subtype"
    const val HISTORY = "input_methods_subtype_history"
    val KEYS = listOf(ENABLED, DEFAULT, SUBTYPE, HISTORY)
    private const val SEP = "|"

    private fun ids(list: String?) = list.orEmpty().split(':').filter { it.isNotEmpty() }

    fun has(list: String?, id: String) = ids(list).any { it.substringBefore(';') == id }

    /** [id] added at the end; the others kept as they are. */
    fun append(list: String?, id: String) = if (has(list, id)) list.orEmpty() else (ids(list) + id).joinToString(":")

    /** The ledger's one value for the four keys, in [KEYS] order. */
    fun value(vararg v: String?) = KEYS.indices.joinToString(SEP) { v.getOrNull(it).orEmpty() }

    fun parts(value: String): List<String> = value.split(SEP).let { p -> KEYS.indices.map { p.getOrElse(it) { "" } } }

    /**
     * The shell command that writes [value] back exactly; an empty part deletes its key. Android
     * resets the subtype and the history when the default changes, so they go a second later.
     */
    fun command(value: String, quote: (String) -> String): String {
        val p = parts(value)
        fun put(i: Int) = if (p[i].isEmpty()) "settings delete secure ${KEYS[i]}" else "settings put secure ${KEYS[i]} ${quote(p[i])}"
        return "${put(0)}; ${put(1)}; sleep 1; ${put(2)}; ${put(3)}"
    }
}
