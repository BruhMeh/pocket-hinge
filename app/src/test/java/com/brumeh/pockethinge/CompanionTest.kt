package com.brumeh.pockethinge

import com.brumeh.pockethinge.companion.Companion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CompanionTest {
    @Test fun linksTypedByHand() {
        assertEquals("https://gamefaqs.gamespot.com/ds/x", Companion.linkUrl(" gamefaqs.gamespot.com/ds/x "))
        assertEquals("http://a.org", Companion.linkUrl("http://a.org"))
        assertNull(Companion.linkUrl("not a link"))
        assertNull(Companion.linkUrl("localhost"))
        assertNull(Companion.linkUrl(""))
    }

    @Test fun gameFaqsSearchIsOnlyALink() {
        val l = Companion.gameFaqsSearch("Luigi's Mansion & Co")
        assertEquals("GameFAQs: Luigi's Mansion & Co", l.title)
        assertEquals("https://gamefaqs.gamespot.com/search?game=Luigi%27s+Mansion+%26+Co", l.url)
    }
}
