package com.omnitrack.app.ui.components

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import coil3.memory.MemoryCache
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.crossfade
import coil3.request.placeholderMemoryCacheKey
import coil3.size.Precision
import coil3.size.Scale
import kotlin.math.roundToInt

/**
 * Shared screen-bounded hero backdrop pixel dimensions so MainActivity pre-warming
 * and HomeDashboardView hero rendering hit the exact same Coil memory cache entry.
 */
internal fun computeHeroBannerBoundsPx(
    context: Context,
    heroHeightDp: Int = 404
): Pair<Int, Int> {
    val dm = context.resources.displayMetrics
    val targetW = dm.widthPixels.coerceIn(720, 1440)
    val targetH = (heroHeightDp * dm.density).roundToInt().coerceIn(600, 1440)
    return targetW to targetH
}

/**
 * Builds a bounded Coil 3 ImageRequest matching the target view's scale semantics.
 * Defaults to Scale.FILL so portrait images cropped inside landscape slots aren't decoded at Scale.FIT.
 */
internal fun buildBoundedArtworkRequest(
    context: Context,
    model: Any,
    widthPx: Int,
    heightPx: Int,
    scale: Scale = Scale.FILL,
    allowHardware: Boolean = true,
    crossfade: Boolean = false,
    memoryCacheKey: String? = null,
    placeholderMemoryCacheKey: MemoryCache.Key? = null
): ImageRequest {
    val safeW = widthPx.coerceAtLeast(64)
    val safeH = heightPx.coerceAtLeast(64)
    return ImageRequest.Builder(context)
        .data(model)
        .size(safeW, safeH)
        .scale(scale)
        .precision(Precision.INEXACT)
        .allowHardware(allowHardware)
        .crossfade(crossfade)
        .apply {
            if (!memoryCacheKey.isNullOrBlank()) {
                memoryCacheKey(memoryCacheKey)
            }
            if (placeholderMemoryCacheKey != null) {
                placeholderMemoryCacheKey(placeholderMemoryCacheKey)
            }
        }
        .build()
}

@Composable
internal fun rememberBoundedArtworkRequest(
    model: Any?,
    widthPx: Int,
    heightPx: Int,
    scale: Scale = Scale.FILL,
    allowHardware: Boolean = true,
    crossfade: Boolean = false,
    memoryCacheKey: String? = null,
    placeholderMemoryCacheKey: MemoryCache.Key? = null
): ImageRequest? {
    val context = LocalContext.current
    return remember(model, widthPx, heightPx, scale, allowHardware, crossfade, memoryCacheKey, placeholderMemoryCacheKey, context) {
        model?.let {
            buildBoundedArtworkRequest(
                context = context,
                model = it,
                widthPx = widthPx,
                heightPx = heightPx,
                scale = scale,
                allowHardware = allowHardware,
                crossfade = crossfade,
                memoryCacheKey = memoryCacheKey,
                placeholderMemoryCacheKey = placeholderMemoryCacheKey
            )
        }
    }
}
