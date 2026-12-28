package com.omnitrack.app.data.artwork

import android.content.Context
import coil3.SingletonImageLoader
import coil3.memory.MemoryCache
import com.omnitrack.app.OmniTrackApplication
import com.omnitrack.app.ui.components.BackdropFocusCache
import com.omnitrack.app.ui.components.CoverGlowCache
import com.omnitrack.app.ui.components.invalidateArtworkBackdrop

/**
 * Single shared invalidation point whenever an entry's cover or banner changes.
 * Clears L1/L2 cover glow palettes, blurred backdrops, backdrop focus profiles,
 * local path usability cache, and Coil memory/disk cache entries for the affected artwork.
 */
object ArtworkCacheInvalidator {

    fun invalidate(context: Context? = null, vararg pathsOrUrls: String?) {
        val rawTargets = pathsOrUrls
            .mapNotNull { it?.trim()?.takeIf { s -> s.isNotBlank() && s != "NONE" } }
            .distinct()
        if (rawTargets.isEmpty()) return

        val appContext = context?.applicationContext
            ?: runCatching { OmniTrackApplication.instance.applicationContext }.getOrNull()

        val allVariants = LinkedHashSet<String>(rawTargets.size * 3)
        rawTargets.forEach { raw ->
            allVariants.add(raw)
            ArtworkModelResolver.invalidateLocalPathCache(raw)
            if (raw.startsWith("http://", ignoreCase = true) || raw.startsWith("https://", ignoreCase = true)) {
                allVariants.add(LosslessCoverMapper.toLosslessUrl(raw))
                allVariants.add(LosslessCoverMapper.toGridThumbnailUrl(raw))
                allVariants.add(LosslessCoverMapper.toHeroBackdropUrl(raw))
            }
        }
        val variantArray = allVariants.toTypedArray()

        CoverGlowCache.invalidate(appContext, *variantArray)
        invalidateArtworkBackdrop(*variantArray)
        BackdropFocusCache.invalidate(*variantArray)

        if (appContext != null) {
            runCatching {
                val loader = SingletonImageLoader.get(appContext)
                allVariants.forEach { key ->
                    loader.memoryCache?.remove(MemoryCache.Key(key))
                    loader.memoryCache?.remove(MemoryCache.Key("detail_banner:$key"))
                    loader.memoryCache?.remove(MemoryCache.Key("hero_slide_0:$key"))
                    @Suppress("OPT_IN_USAGE")
                    loader.diskCache?.remove(key)
                }
            }
        }
    }
}
