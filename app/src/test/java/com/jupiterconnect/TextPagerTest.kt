package com.jupiterconnect.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextPagerTest {
    @Test
    fun pagesAreWordAwareNonEmptyAndWithinWidth() {
        val text = "Towards Jubilee Hills Check Post Road West"
        val pages = TextPager.pages(text, 17)
        assertTrue(pages.size >= 2)
        assertTrue(pages.none { it.isBlank() })
        assertTrue(pages.all { it.length <= 17 })
        assertEquals(text, pages.joinToString(" "))
    }

    @Test
    fun longWordIsHardSplitWithoutEmptyPages() {
        val pages = TextPager.pages("Supercalifragilisticexpialidocious", 17)
        assertTrue(pages.size >= 2)
        assertTrue(pages.all { it.length <= 17 })
        assertTrue(pages.none { it.isBlank() })
    }

    @Test
    fun pageAtFlipsOnCadence() {
        val pages = listOf("ONE", "TWO", "THREE")
        assertEquals("ONE", TextPager.pageAt(pages, 0, 2_500))
        assertEquals("TWO", TextPager.pageAt(pages, 2_500, 2_500))
        assertEquals("THREE", TextPager.pageAt(pages, 5_000, 2_500))
        assertEquals("ONE", TextPager.pageAt(pages, 7_500, 2_500))
    }
}
