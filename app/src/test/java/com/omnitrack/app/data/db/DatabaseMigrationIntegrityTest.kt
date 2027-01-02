package com.omnitrack.app.data.db

import android.app.Application
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DatabaseMigrationIntegrityTest {

    @Test
    fun allMigrations_formContiguousChainToVersion39() {
        val migrations = OmniTrackDatabase.ALL_MIGRATIONS.toList()
        assertTrue("Expected non-empty migration list", migrations.isNotEmpty())

        val pairs = migrations.map { it.startVersion to it.endVersion }
        assertEquals("Duplicate migration start->end detected", pairs.size, pairs.toSet().size)

        val byStart = migrations.associateBy { it.startVersion }
        val minStart = migrations.minOf { it.startVersion }
        var current = minStart
        var steps = 0
        while (current < 39 && steps < 100) {
            val next = byStart[current]
            assertTrue("Missing migration starting at version $current", next != null)
            assertTrue("Migration must advance version", next!!.endVersion > next.startVersion)
            current = next.endVersion
            steps++
        }
        assertEquals(39, current)
    }

    @Test
    fun publicReleaseV31ToV39_hasEveryRequiredStep() {
        val byStart = OmniTrackDatabase.ALL_MIGRATIONS.associateBy { it.startVersion }
        for (v in 31 until 39) {
            val mig = byStart[v]
            assertTrue("Missing public-upgrade migration $v -> ${v + 1}", mig != null && mig.endVersion == v + 1)
        }
    }

    @Test
    fun publicReleaseV31ToV39_executesCleanlyOnRealSqliteDatabaseAndPreservesRows() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(null) // in-memory SQLite DB
            .callback(object : SupportSQLiteOpenHelper.Callback(31) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        """
                        CREATE TABLE episode_progress (
                            id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                            mediaId INTEGER NOT NULL,
                            seasonNumber INTEGER NOT NULL,
                            episodeNumber INTEGER NOT NULL,
                            isWatched INTEGER NOT NULL DEFAULT 0
                        )
                        """.trimIndent()
                    )
                    db.execSQL(
                        """
                        CREATE TABLE local_epub_files (
                            uri TEXT NOT NULL PRIMARY KEY,
                            folderId TEXT NOT NULL DEFAULT '',
                            mediaId INTEGER DEFAULT NULL,
                            fileName TEXT NOT NULL,
                            manualSortOrder INTEGER DEFAULT NULL,
                            chapterCount INTEGER DEFAULT NULL
                        )
                        """.trimIndent()
                    )
                    db.execSQL(
                        """
                        CREATE TABLE library_groups (
                            id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                            name TEXT NOT NULL
                        )
                        """.trimIndent()
                    )
                    db.execSQL("INSERT INTO episode_progress (mediaId, seasonNumber, episodeNumber, isWatched) VALUES (101, 1, 5, 1)")
                    db.execSQL("INSERT INTO local_epub_files (uri, folderId, mediaId, fileName) VALUES ('content://book/v31', 'f1', 101, 'vol1.epub')")
                    db.execSQL("INSERT INTO library_groups (name) VALUES ('Favorites')")
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()

        val helper = FrameworkSQLiteOpenHelperFactory().create(config)
        val db = helper.writableDatabase
        try {
            val byStart = OmniTrackDatabase.ALL_MIGRATIONS.associateBy { it.startVersion }
            for (v in 31 until 39) {
                byStart.getValue(v).migrate(db)
            }

            // Verify surviving v31 rows + new default columns
            db.query("SELECT mediaId, isNoteSpoiler FROM episode_progress").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(101L, c.getLong(0))
                assertEquals(0, c.getInt(1))
            }
            db.query("SELECT fileName, progressMode, readerLocatorJson, readerEngineOverride FROM local_epub_files WHERE uri = 'content://book/v31'").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("vol1.epub", c.getString(0))
                assertEquals("AUTO", c.getString(1))
                assertTrue(c.isNull(2))
                assertTrue(c.isNull(3))
            }
            db.query("SELECT name, parentGroupId, customCoverPath FROM library_groups").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("Favorites", c.getString(0))
                assertTrue(c.isNull(1))
                assertTrue(c.isNull(2))
            }

            // Verify newly created v33..v39 tables accept inserts with full schema
            db.execSQL("INSERT INTO reader_bookmarks (epubUri, chapterIndex, blockIndex, locatorJson) VALUES ('content://book/v31', 2, 4, '{}')")
            db.execSQL("INSERT INTO reader_highlights (epubUri, chapterIndex, blockIndex, selectedText, applyToEntireBook, locatorJson) VALUES ('content://book/v31', 2, 4, 'Quote', 1, '{}')")
            db.execSQL("INSERT INTO reader_replace_rules (scopeKey, originalText, replacementText) VALUES ('GLOBAL', 'foo', 'bar')")
            db.execSQL("INSERT INTO local_audiobooks (uri, fileName, displayTitle, sortOrder) VALUES ('content://ab/1', 'a.m4b', 'Book', 3)")
            db.execSQL("INSERT INTO audiobook_bookmarks (audiobookUri, chapterIndex, positionMs) VALUES ('content://ab/1', 1, 5000)")
        } finally {
            db.close()
            helper.close()
        }
    }
}
