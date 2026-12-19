package com.brumeh.pockethinge

import com.brumeh.pockethinge.panel.GuideText
import org.junit.Assert.assertEquals
import org.junit.Test

class GuideTextTest {
    private val coded = """
        Contents
         1. Walkthrough        [WLK00]
         2. The Lost City      [WLK03]
         3. Road to Nowhere    [WLK04]
        =====================================
        1. WALKTHROUGH                       [WLK00]
        text
        2.3 The Lost City                    [WLK03]
        text
        2.4 Road to Nowhere                  [WLK04]
        text
    """.trimIndent().lines()

    @Test fun codesMarkSectionsAtTheirLastPlace() {
        val s = GuideText.sections(coded)
        assertEquals(listOf(5, 7, 9), s.map { it.line })
        assertEquals("2.3 The Lost City", s[1].title)
    }

    @Test fun aCodeAloneTakesTheTitleBelowIt() {
        val text = listOf(" 1 - Overview  (m01)", " 2 - About Me  (m02)", " 3 - Basics  (m03)", "", "(m01)", "-------", "---- 1 > OVERVIEW ----", "-------", "x",
            "(m02)", "", "", "", "", "(m03)", "------", "---- 3 > BASICS ----")
        assertEquals(listOf("1 > OVERVIEW", "2 - About Me", "3 > BASICS"), GuideText.sections(text).map { it.title })
    }

    @Test fun shortLinesBetweenRulesAreSections() {
        val text = listOf("----------", "---- 0 > SUMMARY ----", "----------", "a", "a", "=======", "ONE", "=======", "b", "b", "-----", "TWO", "-----")
        assertEquals(listOf(1 to "0 > SUMMARY", 6 to "ONE", 11 to "TWO"), GuideText.sections(text).map { it.line to it.title })
    }

    @Test fun fewerThanThreeShowNothing() {
        assertEquals(emptyList<GuideText.Section>(), GuideText.sections(listOf("=====", "ONE", "=====", "(m01) only", "(m02) two")))
    }

    @Test fun placeIsASectionOrAPercent() {
        val s = GuideText.sections(coded)
        assertEquals("2.3 The Lost City", GuideText.at(s, 8, coded.size))
        assertEquals("50 %", GuideText.at(emptyList(), 50, 101))
        assertEquals("0 %", GuideText.at(emptyList(), 0, 1))
    }

    @Test fun findEveryHitCaseIgnored() {
        assertEquals(
            listOf(GuideText.Hit(0, 4, 3), GuideText.Hit(0, 12, 3), GuideText.Hit(2, 0, 3)),
            GuideText.find(listOf("the gem and Gem", "none", "GEM"), "gem"),
        )
        assertEquals(emptyList<GuideText.Hit>(), GuideText.find(listOf("x"), " "))
    }

    @Test fun onTopAGuideThatFitsStartsAt14UnlessTheReaderWasSetForIt() {
        assertEquals(14, GuideText.topSize(listOf("x".repeat(78), "short"), 12))
        assertEquals(12, GuideText.topSize(listOf("x".repeat(79)), 12))
        assertEquals(11, GuideText.topSize(listOf("short"), 11))
        assertEquals(16, GuideText.topSize(listOf("short"), 16))
    }

    @Test fun sizesStepWithinTheirRange() {
        assertEquals(14, GuideText.bigger(12))
        assertEquals(16, GuideText.bigger(16))
        assertEquals(11, GuideText.smaller(11))
    }

    @Test fun eightyColumnsFitAt12sp() {
        // Monospace advance is about 0.6 em: 80 × 12 sp × 0.6 = 576 dp, inside the panel's 625 dp text column.
        assertEquals(true, 80 * 12 * 0.6 <= 625 - 2 * 12)
    }
}
