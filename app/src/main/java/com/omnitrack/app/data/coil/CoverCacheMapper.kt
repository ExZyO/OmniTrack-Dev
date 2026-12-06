package com.omnitrack.app.data.coil

import coil3.map.Mapper
import coil3.request.Options
import com.omnitrack.app.data.artwork.ArtworkModelResolver
import com.omnitrack.app.data.cache.CoverCache
import java.io.File

/**
 * Maps remote cover URLs to local cached cover files when available in CoverCache,
 * and maps raw absolute filesystem paths to File objects for reliable Coil 3 loading.
 */
class CoverCacheMapper(private val coverCache: CoverCache) : Mapper<String, Any> {
    override fun map(data: String, options: Options): Any? {
        if (data.startsWith("/")) {
            return if (ArtworkModelResolver.isUsableArtworkPath(data)) File(data) else null
        }
        if (!data.startsWith("http://") && !data.startsWith("https://")) return null
        return coverCache.getCachedCoverFileFast(data)
    }
}
