package com.omnitrack.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.omnitrack.app.data.db.dao.AudiobookBookmarkDao
import com.omnitrack.app.data.db.dao.BookEntryDao
import com.omnitrack.app.data.db.dao.BookQuoteDao
import com.omnitrack.app.data.db.dao.CategoryDao
import com.omnitrack.app.data.db.dao.ComicIssueDao
import com.omnitrack.app.data.db.dao.EpisodeProgressDao
import com.omnitrack.app.data.db.dao.FanficChapterDao
import com.omnitrack.app.data.db.dao.GameEntryDao
import com.omnitrack.app.data.db.dao.LibraryGroupDao
import com.omnitrack.app.data.db.dao.LocalAudiobookDao
import com.omnitrack.app.data.db.dao.LocalEpubDao
import com.omnitrack.app.data.db.dao.MediaDao
import com.omnitrack.app.data.db.dao.ReaderBookmarkDao
import com.omnitrack.app.data.db.dao.ReaderHighlightDao
import com.omnitrack.app.data.db.dao.ReaderPendingPositionDao
import com.omnitrack.app.data.db.dao.ReaderReplaceRuleDao
import com.omnitrack.app.data.db.dao.ReaderSessionDao
import com.omnitrack.app.data.db.dao.SeasonMetaDao
import com.omnitrack.app.data.db.dao.SyncQueueDao
import com.omnitrack.app.data.db.dao.VnRouteDao
import com.omnitrack.app.data.db.entity.AudiobookBookmarkEntity
import com.omnitrack.app.data.db.entity.BookEntryEntity
import com.omnitrack.app.data.db.entity.BookQuoteEntity
import com.omnitrack.app.data.db.entity.CategoryEntity
import com.omnitrack.app.data.db.entity.ComicIssueEntity
import com.omnitrack.app.data.db.entity.EpisodeProgressEntity
import com.omnitrack.app.data.db.entity.FanficChapterEntity
import com.omnitrack.app.data.db.entity.GameEntryEntity
import com.omnitrack.app.data.db.entity.LibraryGroupEntity
import com.omnitrack.app.data.db.entity.LibraryGroupItemEntity
import com.omnitrack.app.data.db.entity.LocalAudiobookEntity
import com.omnitrack.app.data.db.entity.LocalEpubFileEntity
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.db.entity.ReaderBookmarkEntity
import com.omnitrack.app.data.db.entity.ReaderHighlightEntity
import com.omnitrack.app.data.db.entity.ReaderPendingPositionEntity
import com.omnitrack.app.data.db.entity.ReaderReplaceRuleEntity
import com.omnitrack.app.data.db.entity.ReaderSessionEntity
import com.omnitrack.app.data.db.entity.SeasonMetaEntity
import com.omnitrack.app.data.db.entity.SyncQueueEntity
import com.omnitrack.app.data.db.entity.VnRouteEntity

@Database(
    entities = [
        MediaItemEntity::class,
        CategoryEntity::class,
        SyncQueueEntity::class,
        EpisodeProgressEntity::class,
        VnRouteEntity::class,
        GameEntryEntity::class,
        BookEntryEntity::class,
        BookQuoteEntity::class,
        ComicIssueEntity::class,
        FanficChapterEntity::class,
        SeasonMetaEntity::class,
        LibraryGroupEntity::class,
        LibraryGroupItemEntity::class,
        LocalEpubFileEntity::class,
        ReaderBookmarkEntity::class,
        ReaderHighlightEntity::class,
        ReaderSessionEntity::class,
        ReaderReplaceRuleEntity::class,
        ReaderPendingPositionEntity::class,
        LocalAudiobookEntity::class,
        AudiobookBookmarkEntity::class
    ],
    version = 39,
    exportSchema = true
)
@TypeConverters(Converters::class)
abstract class OmniTrackDatabase : RoomDatabase() {

    abstract fun mediaDao(): MediaDao
    abstract fun categoryDao(): CategoryDao
    abstract fun syncQueueDao(): SyncQueueDao
    abstract fun episodeProgressDao(): EpisodeProgressDao
    abstract fun vnRouteDao(): VnRouteDao
    abstract fun gameEntryDao(): GameEntryDao
    abstract fun bookEntryDao(): BookEntryDao
    abstract fun bookQuoteDao(): BookQuoteDao
    abstract fun comicIssueDao(): ComicIssueDao
    abstract fun fanficChapterDao(): FanficChapterDao
    abstract fun seasonMetaDao(): SeasonMetaDao
    abstract fun libraryGroupDao(): LibraryGroupDao
    abstract fun localEpubDao(): LocalEpubDao
    abstract fun readerBookmarkDao(): ReaderBookmarkDao
    abstract fun readerHighlightDao(): ReaderHighlightDao
    abstract fun readerSessionDao(): ReaderSessionDao
    abstract fun readerReplaceRuleDao(): ReaderReplaceRuleDao
    abstract fun readerPendingPositionDao(): ReaderPendingPositionDao
    abstract fun localAudiobookDao(): LocalAudiobookDao
    abstract fun audiobookBookmarkDao(): AudiobookBookmarkDao

    companion object {
        @Volatile
        private var INSTANCE: OmniTrackDatabase? = null

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE media_items ADD COLUMN playtimeHours REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE media_items ADD COLUMN steamAchievementsUnlocked INTEGER")
                db.execSQL("ALTER TABLE media_items ADD COLUMN steamAchievementsTotal INTEGER")
                db.execSQL("ALTER TABLE media_items ADD COLUMN platforms TEXT")
                db.execSQL("ALTER TABLE media_items ADD COLUMN trackerProgressOverrides TEXT")
            }
        }

        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE media_items ADD COLUMN traktScore INTEGER")
                db.execSQL("ALTER TABLE media_items ADD COLUMN audienceScore INTEGER")
                db.execSQL("ALTER TABLE media_items ADD COLUMN releaseYear TEXT")
            }
        }

        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS episode_progress (
                        mediaId INTEGER NOT NULL,
                        seasonNumber INTEGER NOT NULL,
                        episodeNumber INTEGER NOT NULL,
                        isWatched INTEGER NOT NULL DEFAULT 0,
                        watchedAtMs INTEGER,
                        PRIMARY KEY (mediaId, seasonNumber, episodeNumber)
                    )
                """.trimIndent())
            }
        }

        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE media_items ADD COLUMN imdbId TEXT")
            }
        }

        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE media_items ADD COLUMN originCountry TEXT")
                db.execSQL("ALTER TABLE media_items ADD COLUMN mangadexId TEXT")
            }
        }

        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE episode_progress ADD COLUMN userRating REAL")
                db.execSQL("ALTER TABLE episode_progress ADD COLUMN userNote TEXT")
                db.execSQL("ALTER TABLE episode_progress ADD COLUMN isBookmarked INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE episode_progress ADD COLUMN customLabel TEXT")
            }
        }

        val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS vn_routes (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        mediaId INTEGER NOT NULL,
                        routeName TEXT NOT NULL,
                        routeType TEXT NOT NULL DEFAULT 'HEROINE',
                        characterId TEXT,
                        characterImageUrl TEXT,
                        isCompleted INTEGER NOT NULL DEFAULT 0,
                        completedAtMs INTEGER,
                        userRating REAL,
                        userNote TEXT,
                        isBookmarked INTEGER NOT NULL DEFAULT 0,
                        isSpoiler INTEGER NOT NULL DEFAULT 0,
                        sortOrder INTEGER NOT NULL DEFAULT 0
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX IF NOT EXISTS index_vn_routes_mediaId ON vn_routes(mediaId)")
            }
        }

        val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE media_items ADD COLUMN steamAppId INTEGER")
                db.execSQL("ALTER TABLE media_items ADD COLUMN gameCompletionTier TEXT")
                db.execSQL("UPDATE media_items SET steamAppId = igdbId, igdbId = NULL WHERE mediaType = 'GAME' AND igdbId IS NOT NULL AND steamAppId IS NULL")
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS game_entries (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        mediaId INTEGER NOT NULL,
                        entryName TEXT NOT NULL,
                        entryType TEXT NOT NULL DEFAULT 'PLAYTHROUGH',
                        igdbExpansionId INTEGER,
                        coverUrl TEXT,
                        platform TEXT,
                        completionTier TEXT NOT NULL DEFAULT 'NONE',
                        difficulty TEXT,
                        hoursSpent REAL,
                        startedAtMs INTEGER,
                        completedAtMs INTEGER,
                        isCompleted INTEGER NOT NULL DEFAULT 0,
                        userRating REAL,
                        userNote TEXT,
                        isBookmarked INTEGER NOT NULL DEFAULT 0,
                        sortOrder INTEGER NOT NULL DEFAULT 0
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX IF NOT EXISTS index_game_entries_mediaId ON game_entries(mediaId)")
            }
        }

        val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE media_items ADD COLUMN openLibraryId TEXT")
                db.execSQL("ALTER TABLE media_items ADD COLUMN isbn TEXT")
                db.execSQL("ALTER TABLE media_items ADD COLUMN bookAuthor TEXT")
                db.execSQL("ALTER TABLE media_items ADD COLUMN bookFormat TEXT")
                db.execSQL("ALTER TABLE media_items ADD COLUMN bookTrackingMode TEXT")
                db.execSQL("ALTER TABLE media_items ADD COLUMN bookAudioMinutes INTEGER")
                db.execSQL("ALTER TABLE media_items ADD COLUMN bookTotalAudioMinutes INTEGER")
                db.execSQL("ALTER TABLE media_items ADD COLUMN bookTranslator TEXT")
                db.execSQL("ALTER TABLE media_items ADD COLUMN bookEditionLabel TEXT")
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS book_entries (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        mediaId INTEGER NOT NULL,
                        entryName TEXT NOT NULL,
                        entryType TEXT NOT NULL DEFAULT 'BOOK_PART',
                        pagesOrLines INTEGER,
                        translator TEXT,
                        editionLabel TEXT,
                        isCompleted INTEGER NOT NULL DEFAULT 0,
                        completedAtMs INTEGER,
                        userRating REAL,
                        userNote TEXT,
                        isBookmarked INTEGER NOT NULL DEFAULT 0,
                        sortOrder INTEGER NOT NULL DEFAULT 0
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX IF NOT EXISTS index_book_entries_mediaId ON book_entries(mediaId)")
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS book_quotes (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        mediaId INTEGER NOT NULL,
                        quoteText TEXT NOT NULL,
                        locationRef TEXT,
                        personalNote TEXT,
                        isFavorite INTEGER NOT NULL DEFAULT 0,
                        createdAtMs INTEGER NOT NULL DEFAULT 0
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX IF NOT EXISTS index_book_quotes_mediaId ON book_quotes(mediaId)")
            }
        }

        val MIGRATION_16_17 = object : Migration(16, 17) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE media_items ADD COLUMN excludedArtSources TEXT")
            }
        }

        val MIGRATION_17_18 = object : Migration(17, 18) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE media_items ADD COLUMN comicVineId INTEGER")
                db.execSQL("ALTER TABLE media_items ADD COLUMN metronId INTEGER")
                db.execSQL("ALTER TABLE media_items ADD COLUMN comicPublisher TEXT")
                db.execSQL("ALTER TABLE media_items ADD COLUMN comicFormat TEXT")
                db.execSQL("ALTER TABLE media_items ADD COLUMN comicTrackingMode TEXT")
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS comic_issues (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        mediaId INTEGER NOT NULL,
                        issueNumber TEXT NOT NULL,
                        issueTitle TEXT,
                        entryType TEXT NOT NULL DEFAULT 'ISSUE',
                        storyArc TEXT,
                        coverUrl TEXT,
                        storeDate TEXT,
                        coverDate TEXT,
                        isRead INTEGER NOT NULL DEFAULT 0,
                        readAtMs INTEGER,
                        userRating REAL,
                        userNote TEXT,
                        isBookmarked INTEGER NOT NULL DEFAULT 0,
                        sortOrder INTEGER NOT NULL DEFAULT 0
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX IF NOT EXISTS index_comic_issues_mediaId ON comic_issues(mediaId)")
            }
        }

        val MIGRATION_18_19 = object : Migration(18, 19) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE media_items ADD COLUMN isCustomEntry INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE media_items ADD COLUMN bannerFocalX REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE media_items ADD COLUMN bannerFocalY REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE media_items ADD COLUMN bannerZoom REAL NOT NULL DEFAULT 1.0")
            }
        }

        val MIGRATION_19_20 = object : Migration(19, 20) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE media_items ADD COLUMN personalNotes TEXT")
                db.execSQL("ALTER TABLE media_items ADD COLUMN startedAtMs INTEGER")
                db.execSQL("ALTER TABLE media_items ADD COLUMN finishedAtMs INTEGER")
                db.execSQL("ALTER TABLE media_items ADD COLUMN volumesProgress INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE media_items ADD COLUMN rewatchCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE media_items ADD COLUMN anilistCustomLists TEXT")
                db.execSQL("ALTER TABLE media_items ADD COLUMN anilistHiddenFromStatus INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE media_items ADD COLUMN malPriority INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE media_items ADD COLUMN malTags TEXT")
                db.execSQL("ALTER TABLE media_items ADD COLUMN malRewatching INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE media_items ADD COLUMN bangumiTags TEXT")
                db.execSQL("ALTER TABLE media_items ADD COLUMN matchedTrackerMetaJson TEXT")
                db.execSQL("ALTER TABLE media_items ADD COLUMN trackerOverridesJson TEXT")
            }
        }

        val MIGRATION_20_21 = object : Migration(20, 21) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE media_items ADD COLUMN fanficSourceSite TEXT")
                db.execSQL("ALTER TABLE media_items ADD COLUMN fanficSourceUrl TEXT")
                db.execSQL("ALTER TABLE media_items ADD COLUMN fanficWorkId TEXT")
                db.execSQL("ALTER TABLE media_items ADD COLUMN fanficPrimaryFandom TEXT")
                db.execSQL("ALTER TABLE media_items ADD COLUMN fanficWordCount INTEGER")
                db.execSQL("ALTER TABLE media_items ADD COLUMN fanficRating TEXT")
                db.execSQL("ALTER TABLE media_items ADD COLUMN fanficWorkStatus TEXT")
                db.execSQL("ALTER TABLE media_items ADD COLUMN fanficIsCrossover INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE media_items ADD COLUMN fanficTagsSearch TEXT")
                db.execSQL("ALTER TABLE media_items ADD COLUMN fanficMetaJson TEXT")
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS fanfic_chapters (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        mediaId INTEGER NOT NULL,
                        chapterNumber INTEGER NOT NULL,
                        title TEXT NOT NULL,
                        category TEXT NOT NULL DEFAULT 'MAIN',
                        sourceSite TEXT NOT NULL DEFAULT 'AO3',
                        chapterUrl TEXT,
                        wordCount INTEGER,
                        publishedDate TEXT,
                        isRead INTEGER NOT NULL DEFAULT 0,
                        readAtMs INTEGER,
                        userRating REAL,
                        userNote TEXT,
                        isBookmarked INTEGER NOT NULL DEFAULT 0,
                        sortOrder INTEGER NOT NULL DEFAULT 0
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX IF NOT EXISTS index_fanfic_chapters_mediaId ON fanfic_chapters(mediaId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_fanfic_chapters_category ON fanfic_chapters(category)")
            }
        }

        val MIGRATION_21_22 = object : Migration(21, 22) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE vn_routes ADD COLUMN playtimeHours REAL")
            }
        }

        val MIGRATION_22_23 = object : Migration(22, 23) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE vn_routes ADD COLUMN imageFocalX REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE vn_routes ADD COLUMN imageFocalY REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE vn_routes ADD COLUMN imageZoom REAL NOT NULL DEFAULT 1.0")
            }
        }

        val MIGRATION_23_24 = object : Migration(23, 24) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE media_items ADD COLUMN linkedParentMediaId INTEGER")
                db.execSQL("ALTER TABLE media_items ADD COLUMN linkedSeasonNumber INTEGER")
            }
        }

        val MIGRATION_24_25 = object : Migration(24, 25) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE media_items ADD COLUMN crossMediumGroupId TEXT")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_media_items_crossMediumGroupId ON media_items(crossMediumGroupId)")
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS season_meta (
                        mediaId INTEGER NOT NULL,
                        seasonNumber INTEGER NOT NULL,
                        userRating REAL,
                        userNote TEXT,
                        updatedAtMs INTEGER NOT NULL DEFAULT 0,
                        PRIMARY KEY (mediaId, seasonNumber)
                    )
                """.trimIndent())
            }
        }

        val MIGRATION_25_26 = object : Migration(25, 26) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS library_groups (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        name TEXT NOT NULL,
                        createdAtMs INTEGER NOT NULL,
                        updatedAtMs INTEGER NOT NULL
                    )
                """.trimIndent())
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS library_group_items (
                        mediaId INTEGER NOT NULL,
                        groupId INTEGER NOT NULL,
                        sortOrder INTEGER NOT NULL,
                        addedAtMs INTEGER NOT NULL,
                        PRIMARY KEY(mediaId),
                        FOREIGN KEY(groupId) REFERENCES library_groups(id) ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(mediaId) REFERENCES media_items(id) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX IF NOT EXISTS index_library_group_items_groupId_sortOrder ON library_group_items(groupId, sortOrder)")
            }
        }

        val MIGRATION_26_27 = object : Migration(26, 27) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS library_group_items_new (
                        mediaId INTEGER NOT NULL,
                        groupId INTEGER NOT NULL,
                        sortOrder INTEGER NOT NULL,
                        addedAtMs INTEGER NOT NULL,
                        PRIMARY KEY(groupId, mediaId),
                        FOREIGN KEY(groupId) REFERENCES library_groups(id) ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(mediaId) REFERENCES media_items(id) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                """.trimIndent())
                db.execSQL("""
                    INSERT OR IGNORE INTO library_group_items_new (mediaId, groupId, sortOrder, addedAtMs)
                    SELECT mediaId, groupId, sortOrder, addedAtMs FROM library_group_items
                """.trimIndent())
                db.execSQL("DROP TABLE IF EXISTS library_group_items")
                db.execSQL("ALTER TABLE library_group_items_new RENAME TO library_group_items")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_library_group_items_groupId_sortOrder ON library_group_items(groupId, sortOrder)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_library_group_items_mediaId ON library_group_items(mediaId)")
            }
        }

        val MIGRATION_27_28 = object : Migration(27, 28) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE media_items ADD COLUMN searchAliases TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE media_items ADD COLUMN mangaUpdatesId TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE media_items ADD COLUMN kitsuId INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE media_items ADD COLUMN chimanewMangaId INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE media_items ADD COLUMN localEpubUri TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE media_items ADD COLUMN localEpubFolderId TEXT DEFAULT NULL")
            }
        }

        val MIGRATION_28_29 = object : Migration(28, 29) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS local_epub_files (
                        uri TEXT NOT NULL PRIMARY KEY,
                        folderId TEXT NOT NULL,
                        mediaId INTEGER DEFAULT NULL,
                        fileName TEXT NOT NULL,
                        displayTitle TEXT NOT NULL,
                        seriesTitle TEXT NOT NULL,
                        author TEXT DEFAULT NULL,
                        volumeNumber INTEGER DEFAULT NULL,
                        coverPath TEXT DEFAULT NULL,
                        lastModifiedMs INTEGER NOT NULL DEFAULT 0,
                        fileSizeBytes INTEGER NOT NULL DEFAULT 0,
                        moonProgressPercent REAL DEFAULT NULL,
                        moonChapterIndex INTEGER DEFAULT NULL,
                        moonLastReadMs INTEGER DEFAULT NULL
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX IF NOT EXISTS index_local_epub_files_mediaId ON local_epub_files(mediaId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_local_epub_files_folderId ON local_epub_files(folderId)")
            }
        }

        val MIGRATION_29_30 = object : Migration(29, 30) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_epub_files ADD COLUMN volumeLabel TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE local_epub_files ADD COLUMN volumeSortKey REAL DEFAULT NULL")
            }
        }

        val MIGRATION_30_31 = object : Migration(30, 31) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_epub_files ADD COLUMN manualSortOrder INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE local_epub_files ADD COLUMN chapterCount INTEGER DEFAULT NULL")
            }
        }

        val MIGRATION_31_32 = object : Migration(31, 32) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE episode_progress ADD COLUMN isNoteSpoiler INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_32_33 = object : Migration(32, 33) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_epub_files ADD COLUMN subfolderGroup TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE local_epub_files ADD COLUMN isPinned INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE local_epub_files ADD COLUMN wordCount INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE local_epub_files ADD COLUMN readablePath TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE local_epub_files ADD COLUMN readerChapterIndex INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE local_epub_files ADD COLUMN readerBlockIndex INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE local_epub_files ADD COLUMN readerScrollOffsetPx INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE local_epub_files ADD COLUMN readerProgressPercent REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE local_epub_files ADD COLUMN readerLastOpenedMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE local_epub_files ADD COLUMN progressMode TEXT NOT NULL DEFAULT 'AUTO'")
                db.execSQL("ALTER TABLE local_epub_files ADD COLUMN chapterOffset INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE local_epub_files ADD COLUMN manualProgressLocked INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS reader_bookmarks (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        epubUri TEXT NOT NULL,
                        mediaId INTEGER DEFAULT NULL,
                        chapterIndex INTEGER NOT NULL,
                        blockIndex INTEGER NOT NULL,
                        scrollOffsetPx INTEGER NOT NULL DEFAULT 0,
                        progressPercent REAL NOT NULL DEFAULT 0.0,
                        chapterTitle TEXT NOT NULL DEFAULT '',
                        snippet TEXT NOT NULL DEFAULT '',
                        createdAtMs INTEGER NOT NULL DEFAULT 0
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_reader_bookmarks_epubUri ON reader_bookmarks(epubUri)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_reader_bookmarks_mediaId ON reader_bookmarks(mediaId)")
            }
        }

        val MIGRATION_33_34 = object : Migration(33, 34) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE library_groups ADD COLUMN parentGroupId INTEGER DEFAULT NULL")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS reader_highlights (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        epubUri TEXT NOT NULL,
                        chapterIndex INTEGER NOT NULL,
                        blockIndex INTEGER NOT NULL,
                        startOffset INTEGER NOT NULL DEFAULT 0,
                        endOffset INTEGER NOT NULL DEFAULT 0,
                        selectedText TEXT NOT NULL,
                        style TEXT NOT NULL DEFAULT 'HIGHLIGHT',
                        colorArgb INTEGER NOT NULL DEFAULT -5874532,
                        noteText TEXT DEFAULT NULL,
                        progressPercent REAL NOT NULL DEFAULT 0.0,
                        chapterTitle TEXT NOT NULL DEFAULT '',
                        createdAtMs INTEGER NOT NULL DEFAULT 0
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_reader_highlights_epubUri ON reader_highlights(epubUri)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS reader_sessions (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        epubUri TEXT NOT NULL,
                        dateEpochDay INTEGER NOT NULL,
                        durationSeconds INTEGER NOT NULL DEFAULT 0,
                        wordsRead INTEGER NOT NULL DEFAULT 0,
                        avgWpm INTEGER NOT NULL DEFAULT 0,
                        progressPercent REAL NOT NULL DEFAULT 0.0,
                        updatedAtMs INTEGER NOT NULL DEFAULT 0
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_reader_sessions_epubUri ON reader_sessions(epubUri)")
            }
        }

        val MIGRATION_34_35 = object : Migration(34, 35) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS reader_replace_rules (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        scopeKey TEXT NOT NULL DEFAULT 'GLOBAL',
                        originalText TEXT NOT NULL,
                        replacementText TEXT NOT NULL DEFAULT '',
                        isRegex INTEGER NOT NULL DEFAULT 0,
                        caseSensitive INTEGER NOT NULL DEFAULT 0,
                        isTtsFilter INTEGER NOT NULL DEFAULT 0,
                        isEnabled INTEGER NOT NULL DEFAULT 1,
                        sortOrder INTEGER NOT NULL DEFAULT 0
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_reader_replace_rules_scopeKey ON reader_replace_rules(scopeKey)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_reader_replace_rules_isTtsFilter ON reader_replace_rules(isTtsFilter)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS reader_pending_positions (
                        normalizedFileName TEXT NOT NULL PRIMARY KEY,
                        chapterIndex INTEGER NOT NULL DEFAULT 0,
                        charOffset INTEGER NOT NULL DEFAULT 0,
                        progressPercent REAL NOT NULL DEFAULT 0.0,
                        updatedAtMs INTEGER NOT NULL DEFAULT 0
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_35_36 = object : Migration(35, 36) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE reader_highlights ADD COLUMN imagePath TEXT")
                db.execSQL("ALTER TABLE reader_highlights ADD COLUMN applyToEntireBook INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_36_37 = object : Migration(36, 37) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Readium Locator JSON + per-book engine override
                // (readerEngineOverride: NULL inherit global, 1 Readium, 0 Native).
                db.execSQL("ALTER TABLE local_epub_files ADD COLUMN readerLocatorJson TEXT")
                db.execSQL("ALTER TABLE local_epub_files ADD COLUMN readerEngineOverride INTEGER")
                db.execSQL("ALTER TABLE reader_bookmarks ADD COLUMN locatorJson TEXT")
                db.execSQL("ALTER TABLE reader_highlights ADD COLUMN locatorJson TEXT")
                db.execSQL("ALTER TABLE reader_pending_positions ADD COLUMN locatorJson TEXT")
            }
        }

        val MIGRATION_37_38 = object : Migration(37, 38) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS local_audiobooks (
                        uri TEXT NOT NULL PRIMARY KEY,
                        folderId TEXT NOT NULL DEFAULT '',
                        mediaId INTEGER,
                        epubUri TEXT,
                        fileName TEXT NOT NULL,
                        displayTitle TEXT NOT NULL,
                        author TEXT,
                        coverPath TEXT,
                        isMultiFileFolder INTEGER NOT NULL DEFAULT 0,
                        trackUrisJson TEXT,
                        chaptersJson TEXT,
                        durationMs INTEGER NOT NULL DEFAULT 0,
                        positionMs INTEGER NOT NULL DEFAULT 0,
                        chapterIndex INTEGER NOT NULL DEFAULT 0,
                        playbackSpeed REAL NOT NULL DEFAULT 1.0,
                        chapterSyncOffset INTEGER NOT NULL DEFAULT 0,
                        syncMode TEXT,
                        skipSilence INTEGER,
                        voiceBoostDb INTEGER,
                        nightLeveling INTEGER,
                        usePerBookProfile INTEGER NOT NULL DEFAULT 1,
                        lastPlayedMs INTEGER NOT NULL DEFAULT 0,
                        fileSizeBytes INTEGER NOT NULL DEFAULT 0,
                        lastModifiedMs INTEGER NOT NULL DEFAULT 0
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_local_audiobooks_mediaId ON local_audiobooks(mediaId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_local_audiobooks_epubUri ON local_audiobooks(epubUri)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_local_audiobooks_folderId ON local_audiobooks(folderId)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS audiobook_bookmarks (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        audiobookUri TEXT NOT NULL,
                        mediaId INTEGER,
                        chapterIndex INTEGER NOT NULL DEFAULT 0,
                        chapterTitle TEXT NOT NULL DEFAULT '',
                        positionMs INTEGER NOT NULL DEFAULT 0,
                        note TEXT NOT NULL DEFAULT '',
                        createdAtMs INTEGER NOT NULL DEFAULT 0
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_audiobook_bookmarks_audiobookUri ON audiobook_bookmarks(audiobookUri)")
            }
        }

        val MIGRATION_38_39 = object : Migration(38, 39) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE local_audiobooks ADD COLUMN sortOrder INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE library_groups ADD COLUMN customCoverPath TEXT")
            }
        }

        val ALL_MIGRATIONS: Array<Migration> = arrayOf(
            MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11,
            MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15,
            MIGRATION_15_16, MIGRATION_16_17, MIGRATION_17_18, MIGRATION_18_19,
            MIGRATION_19_20, MIGRATION_20_21, MIGRATION_21_22, MIGRATION_22_23,
            MIGRATION_23_24, MIGRATION_24_25, MIGRATION_25_26, MIGRATION_26_27,
            MIGRATION_27_28, MIGRATION_28_29, MIGRATION_29_30, MIGRATION_30_31,
            MIGRATION_31_32, MIGRATION_32_33, MIGRATION_33_34, MIGRATION_34_35,
            MIGRATION_35_36, MIGRATION_36_37, MIGRATION_37_38, MIGRATION_38_39
        )

        fun getDatabase(context: Context): OmniTrackDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    OmniTrackDatabase::class.java,
                    "omnitrack.db"
                )
                    .addMigrations(*ALL_MIGRATIONS)
                    .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                    .addCallback(object : RoomDatabase.Callback() {
                        override fun onOpen(db: SupportSQLiteDatabase) {
                            super.onOpen(db)
                            try {
                                db.query("PRAGMA foreign_keys = ON").close()
                                db.query("PRAGMA journal_mode = WAL").close()
                                db.query("PRAGMA synchronous = NORMAL").close()
                                db.query("PRAGMA cache_size = -32000").close()
                                db.query("PRAGMA temp_store = MEMORY").close()
                                db.query("PRAGMA mmap_size = 268435456").close()
                            } catch (_: Exception) {}
                        }
                    })
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
