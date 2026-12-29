package com.omnitrack.app

import com.omnitrack.app.ui.components.AniListLinkType
import com.omnitrack.app.ui.components.parseAniListLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AniListLinkTest {
    @Test fun characterLink() {
        val link = parseAniListLink("https://anilist.co/character/12345/Ainz", "Ainz")
        assertEquals(AniListLinkType.CHARACTER, link?.type)
        assertEquals(12345L, link?.id)
        assertEquals("Ainz", link?.label)
    }
    @Test fun staffAnimeMangaLinks() {
        assertEquals(AniListLinkType.STAFF, parseAniListLink("/staff/77/Name")?.type)
        assertEquals(AniListLinkType.ANIME, parseAniListLink("https://anilist.co/anime/9253/")?.type)
        assertEquals(AniListLinkType.MANGA, parseAniListLink("https://anilist.co/manga/30002?x=1")?.type)
    }
    @Test fun nonAniListAndBadIdsRejected() {
        assertNull(parseAniListLink("https://example.com/character/1"))
        assertNull(parseAniListLink("https://anilist.co/character/0"))
        assertNull(parseAniListLink("https://anilist.co/user/1"))
        assertNull(parseAniListLink(""))
    }
}
