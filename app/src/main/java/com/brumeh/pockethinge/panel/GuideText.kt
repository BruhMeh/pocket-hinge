package com.brumeh.pockethinge.panel

/** A saved text guide's sections and searches, from its own text. Pure, checked in tests. */
object GuideText {
    data class Section(val line: Int, val title: String)

    /** [length]: the query's when it was found; the query on screen may be newer than the hits. */
    data class Hit(val line: Int, val start: Int, val length: Int)

    /** The reader's text sizes in sp; 12 fits 80 columns in the panel. */
    val SIZES = listOf(11, 12, 14, 16)

    // A section code as authors write them: [WLK03], (m09.1).
    private val CODE = Regex("""[\[(]([A-Za-z]{1,5}\d{1,3}(?:\.\d{1,2})?)[\])]""")
    private val RULE = Regex("""^\s*[=\-*#~_+]{5,}\s*$""")
    private val TRIM = Regex("""^[\s=\-*#~_+|]+|[\s=\-*#~_+|]+$""")

    /**
     * The guide's headings. Section codes win: a code's last line is its section (the contents list
     * names every code first); a code alone on its line takes its title from the next line with words,
     * else from the contents list. Else a short line between two rules. Shown only when there are at
     * least 3, so a wrong list never shows.
     */
    fun sections(lines: List<String>): List<Section> {
        val first = HashMap<String, Int>()
        val last = LinkedHashMap<String, Int>()
        lines.forEachIndexed { i, l ->
            CODE.findAll(l).forEach { val c = it.groupValues[1].lowercase(); first.putIfAbsent(c, i); last[c] = i }
        }
        val coded = last.entries.distinctBy { it.value }.sortedBy { it.value }.map { (code, i) ->
            val own = title(lines[i].replace(CODE, ""))
            val next = (i + 1..minOf(i + 3, lines.size - 1)).map { title(lines[it]) }.firstOrNull { it.isNotEmpty() && !CODE.containsMatchIn(it) }
            Section(i, own.ifEmpty { next ?: title(lines[first.getValue(code)].replace(CODE, "")).ifEmpty { title(lines[i]) } })
        }
        if (coded.size >= 3) return coded
        val ruled = (1 until lines.size - 1).filter { i ->
            val l = lines[i].trim()
            l.isNotEmpty() && l.length <= 70 && !RULE.matches(l) && RULE.matches(lines[i - 1]) && RULE.matches(lines[i + 1])
        }.map { Section(it, title(lines[it])) }
        return if (ruled.size >= 3) ruled else emptyList()
    }

    private fun title(line: String) = line.replace(TRIM, "").replace(Regex("""\s{2,}"""), " ")

    /** Where reading stopped: the section the first visible line is in, else how far through. */
    fun at(sections: List<Section>, first: Int, total: Int): String =
        sections.lastOrNull { it.line <= first }?.title ?: "${if (total <= 1) 0 else (first * 100 / (total - 1)).coerceIn(0, 100)} %"

    /** Every place [query] is found, case ignored; nothing for an empty query. */
    fun find(lines: List<String>, query: String): List<Hit> {
        if (query.isBlank()) return emptyList()
        val hits = ArrayList<Hit>()
        lines.forEachIndexed { i, l ->
            var from = l.indexOf(query, ignoreCase = true)
            while (from >= 0) {
                hits += Hit(i, from, query.length)
                from = l.indexOf(query, from + query.length, ignoreCase = true)
            }
        }
        return hits
    }

    /** The widest guide line that 14 sp fits across the panel on the top screen (729 dp of text, monospace). */
    const val TOP_COLUMNS_14 = 78

    /**
     * The reader's first size on the top screen: 14 sp when the guide's widest line fits there, unless the reader was
     * set to another size for this guide ([saved] is not the default 12).
     */
    fun topSize(lines: List<String>, saved: Int): Int =
        if (saved == 12 && (lines.maxOfOrNull { it.length } ?: 0) <= TOP_COLUMNS_14) 14 else saved

    fun bigger(size: Int) = SIZES.firstOrNull { it > size } ?: SIZES.last()
    fun smaller(size: Int) = SIZES.lastOrNull { it < size } ?: SIZES.first()
}
