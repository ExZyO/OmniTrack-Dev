package com.omnitrack.app.ui.components

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.palette.graphics.Palette
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.size.Precision
import coil3.toBitmap
import com.omnitrack.app.data.artwork.LosslessCoverMapper
import com.omnitrack.app.ui.theme.AccentArctic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

// Process-level cache for extracted dominant colors to avoid re-extracting palettes
private val dominantColorCache = android.util.LruCache<String, Int>(256)

// Serialize palette extraction: at most one decode+quantize at a time, so fast
// hero/detail swipes cannot stack parallel Palette work on top of scrolling.
private val paletteMutex = Mutex()

/**
 * Extracts the primary vibrant/dominant tint color from an image URL using AndroidX Palette.
 * Returns a reactive state that updates gracefully when the image loads.
 * Optimized with in-memory caching and downsampled 128px decoding for ultra-fast generation.
 */
@Composable
fun rememberCoverDominantColor(
    imageUrl: String?,
    fallbackColor: Color = AccentArctic
): Color {
    val context = LocalContext.current
    val cacheKey = remember(imageUrl) { imageUrl?.takeIf { it.isNotBlank() }?.let { LosslessCoverMapper.toLosslessUrl(it) } }
    val thumbUrl = remember(imageUrl) { imageUrl?.let { LosslessCoverMapper.toGridThumbnailUrl(it) } }
    // Not keyed: keep previous glow until new colour extracted (no fallback flash on gesture switch)
    val colorState = remember {
        mutableStateOf(cacheKey?.let { dominantColorCache.get(it)?.let(::Color) } ?: fallbackColor)
    }

    LaunchedEffect(thumbUrl) {
        if (thumbUrl.isNullOrBlank()) {
            colorState.value = fallbackColor
            return@LaunchedEffect
        }

        dominantColorCache.get(cacheKey ?: thumbUrl)?.let { cached ->
            colorState.value = Color(cached)
            return@LaunchedEffect
        }

        // Settle gate: if the target changes again quickly (swipe/scroll), this
        // effect is cancelled before any decode or Palette work starts.
        delay(180)
        dominantColorCache.get(cacheKey ?: thumbUrl)?.let { cached ->
            colorState.value = Color(cached)
            return@LaunchedEffect
        }

        paletteMutex.withLock {
        withContext(Dispatchers.IO) {
            try {
                val request = ImageRequest.Builder(context)
                    .data(thumbUrl)
                    .size(128)
                    .precision(Precision.INEXACT)
                    .allowHardware(false)
                    .build()

                val result = SingletonImageLoader.get(context).execute(request)
                if (result is SuccessResult) {
                    val rawBitmap = result.image.toBitmap()
                    val softwareBitmap = if (rawBitmap.config == Bitmap.Config.HARDWARE) {
                        rawBitmap.copy(Bitmap.Config.ARGB_8888, false)
                    } else {
                        rawBitmap
                    }

                    val palette = Palette.from(softwareBitmap)
                        .maximumColorCount(16)
                        .generate()

                    val targetRgb = palette.vibrantSwatch?.rgb
                        ?: palette.dominantSwatch?.rgb
                        ?: palette.mutedSwatch?.rgb

                    if (targetRgb != null) {
                        dominantColorCache.put(cacheKey ?: thumbUrl, targetRgb)
                        withContext(Dispatchers.Main) { colorState.value = Color(targetRgb) }
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                // Gracefully retain fallback color on network or decode failures
            }
        }
        }
    }

    return colorState.value
}
