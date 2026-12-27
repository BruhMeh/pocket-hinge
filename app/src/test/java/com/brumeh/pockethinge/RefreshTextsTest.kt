package com.brumeh.pockethinge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The top screen's refresh texts: a top below 120 Hz shows its own frames later, the bottom screen's touches don't
 * change with it (measured with a finger), and no text gives a figure.
 */
class RefreshTextsTest {
    private val keys = listOf("fix_refresh_fast_desc", "fix_refresh_slow_desc", "check_slow_top")

    /** What the old texts said: the bottom shows touches later. */
    private val wrong = mapOf(
        "values" to listOf("show touches a little later", "touches there can show", "delay what it shows"),
        "values-pt-rBR" to listOf("os toques nela podem aparecer", "pode mostrar os toques", "atrasar o que ela mostra"),
        "values-es" to listOf("los toques en ella pueden verse", "puede mostrar los toques", "retrasar lo que muestra"),
    )

    private fun strings(dir: String): Map<String, String> {
        val f = listOf(File("src/main/res/$dir/strings.xml"), File("app/src/main/res/$dir/strings.xml")).first { it.exists() }
        return Regex("""<string name="([^"]+)">(.*?)</string>""", RegexOption.DOT_MATCHES_ALL).findAll(f.readText()).associate { it.groupValues[1] to it.groupValues[2] }
    }

    @Test fun theBottomIsNotSaidToShowTouchesLaterAndNoFigureIsGiven() {
        for ((dir, phrases) in wrong) {
            val s = strings(dir)
            for (k in keys) {
                val t = s[k]
                assertTrue("$dir has no $k", t != null)
                for (p in phrases) assertTrue("$dir $k still says \"$p\": $t", !t!!.contains(p, ignoreCase = true))
                assertEquals("$dir $k gives a figure: $t", null, Regex("""\d+\s*ms""").find(t!!)?.value)
            }
        }
    }
}
