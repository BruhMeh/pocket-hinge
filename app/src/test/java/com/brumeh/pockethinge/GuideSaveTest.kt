package com.brumeh.pockethinge

import com.brumeh.pockethinge.companion.GuideSave
import com.brumeh.pockethinge.companion.SaveState
import com.brumeh.pockethinge.companion.SavedGuide
import com.brumeh.pockethinge.companion.SavedKind
import com.brumeh.pockethinge.panel.GuidePage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GuideSaveTest {
    private val faq = "https://gamefaqs.gamespot.com/ps/197112-crash-bandicoot/faqs/12345"
    private fun text(vararg pages: String) =
        SavedGuide("a", "Walkthrough", "someone", pages.first(), pages.toList(), SavedKind.TEXT, "a.txt", 10, 0)

    @Test fun pagesOfOneGuideShareTheirBase() {
        assertEquals(faq, GuideSave.base("$faq/section-2?page=1#top"))
        assertEquals(faq, GuideSave.base("$faq?page=3"))
        assertEquals("https://a.b/c", GuideSave.base("https://a.b/c/?x=1#y"))
    }

    @Test fun eachPageIsAddedOnceInOrder() {
        assertEquals(SaveState.New, GuideSave.state(emptyList(), faq))
        val one = text(faq)
        assertEquals(SaveState.Saved, GuideSave.state(listOf(one), faq))
        assertEquals(SaveState.More(one, 2), GuideSave.state(listOf(one), "$faq?page=2"))
        assertEquals(SaveState.More(text(faq, "$faq?page=2"), 3), GuideSave.state(listOf(text(faq, "$faq?page=2")), "$faq?page=3"))
        assertEquals(SaveState.Saved, GuideSave.state(listOf(text(faq, "$faq?page=2")), "$faq?page=2"))
    }

    @Test fun anHtmlCopyNamesItsSource() {
        assertEquals("FAQ · by someone · https://x.y/z", GuideSave.sourceLine(" FAQ ", "someone", "https://x.y/z"))
        assertEquals("FAQ · https://x.y/z", GuideSave.sourceLine("FAQ", " ", "https://x.y/z"))
        assertEquals("one\n\n==== u ====\n\ntwo", GuideSave.appended("one\n", "two", "u"))
    }

    @Test fun gameKeysMakeSafeFolderNames() {
        assertEquals("rom%3ACrash+Bandicoot+%28USA%29", GuideSave.dirName("rom:Crash Bandicoot (USA)"))
        assertEquals("app%3Aa.b%2Fc", GuideSave.dirName("app:a.b/c"))
    }

    private fun m(pre: Int = 0, main: Int = 0, vararg imgs: GuidePage.Image) = GuidePage.Measure("T", "A", pre, main, imgs.toList())

    @Test fun pageKindDecidesSaveGuide() {
        assertEquals(GuidePage.Kind.PLAIN, GuidePage.kind(m(pre = 90_000, main = 95_000))?.kind)
        assertEquals(GuidePage.Kind.HTML, GuidePage.kind(m(main = 8_000, imgs = arrayOf(GuidePage.Image("s", 100, 100))))?.kind)
        val map = GuidePage.kind(m(main = 600, imgs = arrayOf(GuidePage.Image("map.png", 2400, 1800), GuidePage.Image("logo", 120, 40))))
        assertEquals(GuidePage.Kind.IMAGE to "map.png", map?.kind to map?.image)
        // GameFAQs' map viewer holds its picture twice; the map's own title is the h2.
        val twice = GuidePage.Image("map/18752?raw=1", 661, 1478)
        val chart = GuidePage.kind(GuidePage.Measure("AW – Guides and FAQs", "rickdgray", 0, 0, listOf(twice, twice), "AW - Campaign Unlock Flowchart"))
        assertEquals(GuidePage.Kind.IMAGE to "AW - Campaign Unlock Flowchart", chart?.kind to chart?.title)
        // A written guide: its h2 names it, without the author GameFAQs appends.
        val html = GuidePage.kind(GuidePage.Measure("Introduction & Review", "vasomi", 0, 6_243, emptyList(), "Walkthrough (NS) by vasomi"))
        assertEquals(GuidePage.Kind.HTML to "Walkthrough (NS)", html?.kind to html?.title)
        // A search or list page: some text, small pictures, or several big ones.
        assertNull(GuidePage.kind(m(main = 900)))
        assertNull(GuidePage.kind(m(main = 1_000, imgs = arrayOf(GuidePage.Image("a", 1000, 800), GuidePage.Image("b", 1000, 800)))))
    }

    @Test fun theMeasureIsReadFromThePage() {
        val got = GuidePage.parse("""{"title":" Crash ","author":"x","pre":10,"main":20,"images":[{"src":"m.png","w":3,"h":4}]}""")
        assertEquals(GuidePage.Measure("Crash", "x", 10, 20, listOf(GuidePage.Image("m.png", 3, 4))), got)
        assertNull(GuidePage.parse("null"))
        assertEquals("a\nb", GuidePage.unquote("\"a\\nb\""))
    }

    @Test fun picturesKeepTheirType() {
        assertEquals("jpg", com.brumeh.pockethinge.panel.GuideImage.ext("image/jpeg; charset=x"))
        assertNull(com.brumeh.pockethinge.panel.GuideImage.ext("text/html"))
        val png = com.brumeh.pockethinge.panel.GuideImage.decode("data:image/png;base64,iVBORw==")
        assertEquals("png" to 4, png?.second to png?.first?.size)
        assertNull(com.brumeh.pockethinge.panel.GuideImage.decode("data:text/html;base64,PGI+"))
        assertNull(com.brumeh.pockethinge.panel.GuideImage.decode("x"))
    }
}
