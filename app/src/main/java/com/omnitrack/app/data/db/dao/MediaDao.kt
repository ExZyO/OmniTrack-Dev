package com.omnitrack.app.data.db.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.omnitrack.app.data.db.dto.MediaCardSummary
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import kotlinx.coroutines.flow.Flow

@Dao
interface MediaDao {

    @Query("SELECT id, title, nativeTitle, coverUrl, bannerUrl, clearartUrl, mediaType, status, currentProgress, totalProgress, userRating, lastUpdated, customCoverPath, customBannerPath, artworkRole, communityScore, imdbId, tmdbId, anilistId, malId, originCountry, platform, runtimeMinutes, playtimeHours, platforms, steamAppId, gameCompletionTier, openLibraryId, bookAuthor, bookFormat, bookTrackingMode, bookAudioMinutes, bookTotalAudioMinutes, comicVineId, metronId, comicPublisher, comicFormat, comicTrackingMode, fanficSourceSite, fanficSourceUrl, fanficWorkId, fanficPrimaryFandom, fanficWordCount, fanficRating, fanficWorkStatus, fanficIsCrossover, fanficTagsSearch, isCustomEntry, bannerFocalX, bannerFocalY, bannerZoom, imdbScore, rtScore, metacriticScore, traktScore, audienceScore, traktId, simklId, vndbId, hardcoverId, bangumiId, comickId, studioOrNetwork, isFavorite, igdbId, linkedParentMediaId, linkedSeasonNumber, searchAliases, localEpubUri FROM media_items ORDER BY lastUpdated DESC")
    fun getAllMediaSummaries(): Flow<List<MediaCardSummary>>

    @Query("SELECT * FROM media_items ORDER BY lastUpdated DESC")
    fun getAllMedia(): Flow<List<MediaItemEntity>>

    @Query("SELECT * FROM media_items WHERE id = :id LIMIT 1")
    fun getMediaById(id: Long): Flow<MediaItemEntity?>

    @Query("SELECT * FROM media_items WHERE id = :id LIMIT 1")
    suspend fun getMediaByIdOnce(id: Long): MediaItemEntity?

    @Query("DELETE FROM media_items WHERE id = :id")
    suspend fun deleteMediaById(id: Long)

    @Query("SELECT * FROM media_items WHERE mediaType = :type ORDER BY lastUpdated DESC")
    fun getMediaByType(type: MediaType): Flow<List<MediaItemEntity>>

    @Query("SELECT * FROM media_items WHERE (:type = 'ALL' OR mediaType = :type) AND (:status = 'ALL' OR status = :status) ORDER BY lastUpdated DESC")
    fun getFilteredMedia(type: MediaType, status: TrackingStatus): Flow<List<MediaItemEntity>>

    @Query("SELECT * FROM media_items WHERE title LIKE '%' || :query || '%' OR nativeTitle LIKE '%' || :query || '%' OR searchAliases LIKE '%' || :query || '%'")
    fun searchMedia(query: String): Flow<List<MediaItemEntity>>

    @Query("SELECT * FROM media_items WHERE anilistId = :anilistId LIMIT 1")
    suspend fun findByAnilistId(anilistId: Long): MediaItemEntity?

    @Query("SELECT * FROM media_items WHERE malId = :malId LIMIT 1")
    suspend fun findByMalId(malId: Long): MediaItemEntity?

    @Query("SELECT * FROM media_items WHERE linkedParentMediaId = :parentId ORDER BY COALESCE(linkedSeasonNumber, 999) ASC, id ASC")
    suspend fun findLinkedChildren(parentId: Long): List<MediaItemEntity>

    @Query("SELECT * FROM media_items WHERE crossMediumGroupId = :groupId ORDER BY id ASC")
    fun observeByCrossMediumGroup(groupId: String): Flow<List<MediaItemEntity>>

    @Query("SELECT * FROM media_items WHERE crossMediumGroupId = :groupId ORDER BY id ASC")
    suspend fun getByCrossMediumGroupOnce(groupId: String): List<MediaItemEntity>

    @Query("UPDATE media_items SET crossMediumGroupId = :groupId, lastUpdated = :updated WHERE id = :id")
    suspend fun updateCrossMediumGroupId(id: Long, groupId: String?, updated: Long = System.currentTimeMillis())

    @Query("UPDATE media_items SET linkedParentMediaId = :parentId, linkedSeasonNumber = :seasonNumber, lastUpdated = :updated WHERE id = :id")
    suspend fun updateLinkedParent(id: Long, parentId: Long?, seasonNumber: Int?, updated: Long = System.currentTimeMillis())

    @Query("SELECT * FROM media_items ORDER BY lastUpdated DESC")
    suspend fun getAllMediaOnce(): List<MediaItemEntity>

    @Query("SELECT * FROM media_items WHERE anilistId IN (:ids)")
    suspend fun findByAnilistIds(ids: List<Long>): List<MediaItemEntity>

    @Query("SELECT * FROM media_items WHERE malId IN (:ids)")
    suspend fun findByMalIds(ids: List<Long>): List<MediaItemEntity>

    @Query("SELECT * FROM media_items WHERE tmdbId = :tmdbId LIMIT 1")
    suspend fun findByTmdbId(tmdbId: Long): MediaItemEntity?

    @Query("SELECT * FROM media_items WHERE vndbId = :vndbId LIMIT 1")
    suspend fun findByVndbId(vndbId: String): MediaItemEntity?

    @Query("SELECT * FROM media_items WHERE steamAppId = :steamAppId AND mediaType = :type LIMIT 1")
    suspend fun findBySteamAppId(steamAppId: Long, type: MediaType = MediaType.GAME): MediaItemEntity?

    @Query("SELECT * FROM media_items WHERE igdbId = :igdbId AND mediaType = :type LIMIT 1")
    suspend fun findByIgdbId(igdbId: Long, type: MediaType = MediaType.GAME): MediaItemEntity?

    @Query("SELECT * FROM media_items WHERE openLibraryId = :openLibraryId AND mediaType = :type LIMIT 1")
    suspend fun findByOpenLibraryId(openLibraryId: String, type: MediaType = MediaType.BOOK): MediaItemEntity?

    @Query("SELECT * FROM media_items WHERE hardcoverId = :hardcoverId AND mediaType = :type LIMIT 1")
    suspend fun findByHardcoverId(hardcoverId: String, type: MediaType = MediaType.BOOK): MediaItemEntity?

    @Query("SELECT * FROM media_items WHERE isbn = :isbn AND mediaType = :type LIMIT 1")
    suspend fun findByIsbn(isbn: String, type: MediaType = MediaType.BOOK): MediaItemEntity?

    @Query("SELECT * FROM media_items WHERE comicVineId = :comicVineId AND mediaType = :type LIMIT 1")
    suspend fun findByComicVineId(comicVineId: Long, type: MediaType = MediaType.COMIC): MediaItemEntity?

    @Query("SELECT * FROM media_items WHERE metronId = :metronId AND mediaType = :type LIMIT 1")
    suspend fun findByMetronId(metronId: Long, type: MediaType = MediaType.COMIC): MediaItemEntity?

    @Query("SELECT * FROM media_items WHERE fanficWorkId = :workId LIMIT 1")
    suspend fun findByFanficWorkId(workId: String): MediaItemEntity?

    @Query("SELECT * FROM media_items WHERE fanficSourceUrl = :url LIMIT 1")
    suspend fun findByFanficUrl(url: String): MediaItemEntity?

    @Query("SELECT * FROM media_items WHERE LOWER(TRIM(title)) = LOWER(TRIM(:title)) AND mediaType = :type LIMIT 1")
    suspend fun findByTitleAndType(title: String, type: MediaType): MediaItemEntity?

    @Query("UPDATE media_items SET currentProgress = :progress, lastUpdated = :updated WHERE id = :id")
    suspend fun updateProgress(id: Long, progress: Double, updated: Long = System.currentTimeMillis())

    @Query("UPDATE media_items SET coverUrl = :coverUrl, lastUpdated = :updated WHERE id = :id")
    suspend fun updateCover(id: Long, coverUrl: String, updated: Long = System.currentTimeMillis())

    @Query("UPDATE media_items SET bannerUrl = :bannerUrl, lastUpdated = :updated WHERE id = :id")
    suspend fun updateBanner(id: Long, bannerUrl: String?, updated: Long = System.currentTimeMillis())

    @Query("UPDATE media_items SET customCoverPath = :path, lastUpdated = :updated WHERE id = :id")
    suspend fun updateCustomCoverPath(id: Long, path: String?, updated: Long = System.currentTimeMillis())

    @Query("UPDATE media_items SET customBannerPath = :path, lastUpdated = :updated WHERE id = :id")
    suspend fun updateCustomBannerPath(id: Long, path: String?, updated: Long = System.currentTimeMillis())

    @Query("UPDATE media_items SET artworkRole = :role, lastUpdated = :updated WHERE id = :id")
    suspend fun updateArtworkRole(id: Long, role: String, updated: Long = System.currentTimeMillis())

    @Query("UPDATE media_items SET bannerFocalX = :focalX, bannerFocalY = :focalY, bannerZoom = :zoom, lastUpdated = :updated WHERE id = :id")
    suspend fun updateBannerFraming(id: Long, focalX: Float, focalY: Float, zoom: Float, updated: Long = System.currentTimeMillis())

    @Query("UPDATE media_items SET clearartUrl = :clearart, communityScore = :score, imdbScore = :imdb, rtScore = :rt, metacriticScore = :meta, traktScore = :trakt, audienceScore = :audience WHERE id = :id")
    suspend fun updateEnrichment(id: Long, clearart: String?, score: Float?, imdb: Float?, rt: Int?, meta: Int?, trakt: Int? = null, audience: Int? = null)

    @Query("UPDATE media_items SET clearartUrl = NULL WHERE isCustomEntry = 0 AND clearartUrl IS NOT NULL")
    suspend fun clearAllNonCustomClearart(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMedia(item: MediaItemEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<MediaItemEntity>)

    @Update
    suspend fun updateMedia(item: MediaItemEntity)

    @Update
    suspend fun updateMediaList(items: List<MediaItemEntity>)

    @Delete
    suspend fun deleteMedia(item: MediaItemEntity)

    @Query("DELETE FROM media_items")
    suspend fun deleteAllMedia()
}
