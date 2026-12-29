package com.omnitrack.app.util

import com.omnitrack.app.data.search.OmniSearchRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class HtmlEntityDecoderTest {

    @Test
    fun decodesHexNonBreakingSpaceAndCommonEntities() {
        val raw = "Darrow is a Red,&#xa0;a member of the lowest caste&#xA0;in the color-coded society&mdash;and he won&#8217;t stop."
        val decoded = HtmlEntityDecoder.decode(raw)
        assertFalse("Raw &#xa0; must not remain", decoded.contains("&#xa0;", ignoreCase = true))
        assertEquals(
            "Darrow is a Red, a member of the lowest caste in the color-coded society\u2014and he won\u2019t stop.",
            decoded
        )
    }

    @Test
    fun decodesDoubleEncodedEntitiesAndPreservesParagraphBreaks() {
        val raw = "First paragraph&amp;#xa0;with&nbsp;spaces.<br/><br/>Second &ldquo;quoted&rdquo; &amp; &#39;clean&#39; line."
        val cleaned = OmniSearchRepository.cleanSynopsis(raw).orEmpty()
        assertFalse(cleaned.contains("&#xa0;", ignoreCase = true))
        assertFalse(cleaned.contains("&nbsp;", ignoreCase = true))
        assertEquals(
            "First paragraph with spaces.\n\nSecond \u201Cquoted\u201D & 'clean' line.",
            cleaned
        )
    }
}
