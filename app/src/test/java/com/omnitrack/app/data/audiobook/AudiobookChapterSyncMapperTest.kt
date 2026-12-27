package com.omnitrack.app.data.audiobook

import com.omnitrack.app.data.reader.EpubChapterMeta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AudiobookChapterSyncMapperTest {

    // Mirrors real-world epic fantasy EPUB structure (front matter + epigraphs + Prologue + BOOK dividers + Chapters)
    private fun sampleEpicEpubChapters(): List<EpubChapterMeta> = listOf(
        EpubChapterMeta(0, "Text/001_CopyrightPage.html", "Copyright Page", null, false),
        EpubChapterMeta(1, "Text/002_TitlePage.html", "Gardens of the Moon", null, false),
        EpubChapterMeta(2, "Text/003_toc.html", "Table of Contents", null, false),
        EpubChapterMeta(3, "Text/004_Dramatis.html", "DRAMATIS PERSONAE", null, true),
        EpubChapterMeta(4, "Text/005_Epigraphs.html", "Epigraphs", null, true),
        EpubChapterMeta(5, "Text/006_Prologue.html", "Prologue", null, true),
        EpubChapterMeta(6, "Text/007_chapter01.html", "BOOK ONE", 1, true), // Note tricky filename + detectedNum!
        EpubChapterMeta(7, "Text/008.html", "CHAPTER ONE", 1, true),
        EpubChapterMeta(8, "Text/009.html", "CHAPTER TWO", 2, true),
        EpubChapterMeta(9, "Text/010_part01.html", "BOOK TWO", null, true),
        EpubChapterMeta(10, "Text/011.html", "CHAPTER THREE", 3, true),
        EpubChapterMeta(11, "Text/012_Glossary.html", "Glossary", null, true)
    )

    private fun genericAudioChapters(count: Int): List<AudiobookChapter> =
        (0 until count).map { i -> AudiobookChapter(i, "Chapter ${i + 1}", i * 600_000L, (i + 1) * 600_000L) }

    @Test
    fun genericTracks_neverJumpOnEpigraphsOrBookDividersAndStayAligned() {
        val epub = sampleEpicEpubChapters()
        val audio = genericAudioChapters(6) // Track 0 = Prologue, Track 1 = Ch 1, Track 2 = Ch 2, Track 3 = Ch 3

        assertTrue(AudiobookChapterSyncMapper.isDividerOrFrontMatter(epub[3])) // Dramatis Personae
        assertTrue(AudiobookChapterSyncMapper.isDividerOrFrontMatter(epub[4])) // Epigraphs
        assertFalse(AudiobookChapterSyncMapper.isDividerOrFrontMatter(epub[5])) // Prologue
        assertTrue(AudiobookChapterSyncMapper.isDividerOrFrontMatter(epub[6])) // BOOK ONE divider
        assertFalse(AudiobookChapterSyncMapper.isDividerOrFrontMatter(epub[7])) // CHAPTER ONE
        assertTrue(AudiobookChapterSyncMapper.isDividerOrFrontMatter(epub[9])) // BOOK TWO divider
        assertTrue(AudiobookChapterSyncMapper.isDividerOrFrontMatter(epub[11])) // Glossary

        // Moving onto Epigraphs or BOOK ONE or Dramatis Personae returns null -> audio NEVER jumps!
        assertNull(AudiobookChapterSyncMapper.resolveAudioChapterForReader(4, epub, audio, 0))
        assertNull(AudiobookChapterSyncMapper.resolveAudioChapterForReader(6, epub, audio, 0))
        assertNull(AudiobookChapterSyncMapper.resolveAudioChapterForReader(9, epub, audio, 0))
        assertNull(AudiobookChapterSyncMapper.resolveAudioChapterForReader(3, epub, audio, 0))
        assertNull(AudiobookChapterSyncMapper.resolveAudioChapterForReader(11, epub, audio, 0))

        // Real story chapters map 1-to-1 with ZERO drift across Part/Book dividers!
        assertEquals(0, AudiobookChapterSyncMapper.resolveAudioChapterForReader(5, epub, audio, 0)) // Prologue -> Track 0
        assertEquals(1, AudiobookChapterSyncMapper.resolveAudioChapterForReader(7, epub, audio, 0)) // Ch 1 -> Track 1
        assertEquals(2, AudiobookChapterSyncMapper.resolveAudioChapterForReader(8, epub, audio, 0)) // Ch 2 -> Track 2
        assertEquals(3, AudiobookChapterSyncMapper.resolveAudioChapterForReader(10, epub, audio, 0)) // Ch 3 -> Track 3

        // Reverse audio -> reader lands directly on CHAPTER THREE (10), skipping BOOK TWO (9)
        assertEquals(5, AudiobookChapterSyncMapper.resolveReaderChapterForAudio(0, epub, audio, 0))
        assertEquals(7, AudiobookChapterSyncMapper.resolveReaderChapterForAudio(1, epub, audio, 0))
        assertEquals(10, AudiobookChapterSyncMapper.resolveReaderChapterForAudio(3, epub, audio, 0))
    }

    @Test
    fun aligningOnPrePrologueEpigraph_doesNotSkipAheadWhenEnteringPrologue() {
        val epub = sampleEpicEpubChapters()
        val audio = genericAudioChapters(6)
        // User sits on Epigraphs (4) while listening to Audio Track 0 ("Chapter 1" = Epigraphs + Prologue)
        val offset = AudiobookChapterSyncMapper.computeAlignedOffset(
            readerChapterIndex = 4,
            audioChapterIndex = 0,
            epubChapters = epub
        )
        // Entering Prologue (5) MUST stay on Track 0 (NOT skip to Track 1!)
        assertEquals(0, AudiobookChapterSyncMapper.resolveAudioChapterForReader(5, epub, audio, offset))
        // Entering BOOK ONE (6) MUST NOT skip!
        assertNull(AudiobookChapterSyncMapper.resolveAudioChapterForReader(6, epub, audio, offset))
        // Entering CHAPTER ONE (7) advances cleanly to Track 1 (NOT Track 3!)
        assertEquals(1, AudiobookChapterSyncMapper.resolveAudioChapterForReader(7, epub, audio, offset))
    }

    @Test
    fun namedAudioChaptersWithOpeningCredits_matchDirectlyByTitleAndNumber() {
        val epub = sampleEpicEpubChapters()
        val namedAudio = listOf(
            AudiobookChapter(0, "Opening Credits", 0L, 60_000L),
            AudiobookChapter(1, "Prologue", 60_000L, 600_000L),
            AudiobookChapter(2, "Chapter 1: Pale", 600_000L, 1_800_000L),
            AudiobookChapter(3, "Chapter 2", 1_800_000L, 3_000_000L),
            AudiobookChapter(4, "Chapter 3", 3_000_000L, 4_200_000L)
        )
        assertTrue(AudiobookChapterSyncMapper.hasDescriptiveAudioTitles(namedAudio))
        assertEquals(1, AudiobookChapterSyncMapper.resolveAudioChapterForReader(5, epub, namedAudio, 0))
        assertNull(AudiobookChapterSyncMapper.resolveAudioChapterForReader(6, epub, namedAudio, 0))
        assertEquals(2, AudiobookChapterSyncMapper.resolveAudioChapterForReader(7, epub, namedAudio, 0))
        assertEquals(4, AudiobookChapterSyncMapper.resolveAudioChapterForReader(10, epub, namedAudio, 0))
        assertEquals(7, AudiobookChapterSyncMapper.resolveReaderChapterForAudio(2, epub, namedAudio, 0))
        assertEquals(10, AudiobookChapterSyncMapper.resolveReaderChapterForAudio(4, epub, namedAudio, 0))
    }

    @Test
    fun positiveOffset_handlesExtraOpeningCreditsTrackOnGenericAudio() {
        val epub = sampleEpicEpubChapters()
        val audio = genericAudioChapters(6)
        // User aligns Prologue (5) to Audio Track 1 (because Track 0 is Credits)
        val offset = AudiobookChapterSyncMapper.computeAlignedOffset(5, 1, epub)
        assertEquals(1, offset)
        assertEquals(1, AudiobookChapterSyncMapper.resolveAudioChapterForReader(5, epub, audio, offset))
        assertNull(AudiobookChapterSyncMapper.resolveAudioChapterForReader(6, epub, audio, offset))
        assertEquals(2, AudiobookChapterSyncMapper.resolveAudioChapterForReader(7, epub, audio, offset))
        assertEquals(4, AudiobookChapterSyncMapper.resolveAudioChapterForReader(10, epub, audio, offset))
    }
}
