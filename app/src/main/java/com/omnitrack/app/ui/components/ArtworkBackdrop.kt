package com.omnitrack.app.ui.components

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.size.Precision
import coil3.toBitmap
import com.omnitrack.app.data.artwork.LosslessCoverMapper
import com.omnitrack.app.ui.theme.AmoledBlack
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext

enum class BackgroundMode(val displayName: String) {
    CINEMATIC("Cinematic Blur"),
    DOMINANT_COLOR("Ambient Glow"),
    NORMAL("Solid AMOLED")
}

private val backdropCache = android.util.LruCache<String, ImageBitmap>(24)
private val backdropLocalStamps = ConcurrentHashMap<String, String>()
private val backdropInvalidationEpoch = MutableStateFlow(0)

private val backdropScrim = Brush.verticalGradient(
    0f to Color.Black.copy(alpha = 0.34f),
    0.55f to Color.Black.copy(alpha = 0.48f),
    1f to Color.Black.copy(alpha = 0.64f)
)

private val backdropInFlight = ConcurrentHashMap<String, Deferred<ImageBitmap?>>()
private val backdropScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

/**
 * Decodes, box-blurs, and caches a backdrop ImageBitmap in memory for instant zero-flash transitions.
 * Concurrent calls for the same art coalesce onto one in-flight job (sibling prewarm
 * vs committed swipe), and the 128px software decode never enters Coil's memory cache.
 */
/**
 * Evicts blurred backdrop bitmaps from memory so changed covers/banners update immediately.
 */
fun invalidateArtworkBackdrop(vararg imageUrls: String?) {
    var changed = false
    imageUrls.forEach { raw ->
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isNotEmpty()) {
            val canonical = LosslessCoverMapper.toLosslessUrl(trimmed)
            listOf(trimmed, canonical).distinct().forEach { k ->
                if (backdropCache.remove(k) != null) changed = true
                backdropLocalStamps.remove(k)
                backdropInFlight.remove(k)?.cancel()
            }
            changed = true
        }
    }
    if (changed) {
        backdropInvalidationEpoch.value = backdropInvalidationEpoch.value + 1
    }
}

suspend fun prefetchArtworkBackdrop(context: Context, imageUrl: String?): ImageBitmap? {
    val rawUrl = imageUrl?.takeIf { it.isNotBlank() } ?: return null
    // Canonical key: sibling pre-warm and main entry may pass thumb/lossless variants of same art
    val cacheKey = LosslessCoverMapper.toLosslessUrl(rawUrl)
    val isLocal = CoverGlowCache.isLocalFilePath(rawUrl)
    if (isLocal) {
        val liveStamp = withContext(Dispatchers.IO) { CoverGlowCache.readLocalFileStamp(rawUrl) }
        if (backdropCache.get(cacheKey) != null && liveStamp != null && backdropLocalStamps[cacheKey] != liveStamp) {
            backdropCache.remove(cacheKey)
            backdropLocalStamps.remove(cacheKey)
        }
    }
    backdropCache.get(cacheKey)?.let { return it }
    val appContext = context.applicationContext
    val deferred = backdropInFlight.computeIfAbsent(cacheKey) {
        backdropScope.async { loadArtworkBackdrop(appContext, rawUrl, cacheKey) }
    }
    deferred.invokeOnCompletion { backdropInFlight.remove(cacheKey, deferred) }
    return deferred.await()
}

private suspend fun loadArtworkBackdrop(context: Context, rawUrl: String, cacheKey: String): ImageBitmap? {
    backdropCache.get(cacheKey)?.let { return it }
    val isLocal = CoverGlowCache.isLocalFilePath(rawUrl)
    val liveStamp = if (isLocal) CoverGlowCache.readLocalFileStamp(rawUrl) else null
    val model = com.omnitrack.app.data.artwork.ArtworkModelResolver.toCoilModel(rawUrl, preferGridThumbnail = true)
        ?: LosslessCoverMapper.toGridThumbnailUrl(rawUrl)
    val request = ImageRequest.Builder(context)
        .data(model)
        .size(128)
        .precision(Precision.INEXACT)
        .allowHardware(false)
        // Never pollute/evict Coil's shared RAM cache with the 128px blur source
        .memoryCachePolicy(CachePolicy.DISABLED)
        .diskCachePolicy(if (isLocal) CachePolicy.DISABLED else CachePolicy.ENABLED)
        .build()
    val result = try {
        SingletonImageLoader.get(context).execute(request) as? SuccessResult
    } catch (ce: CancellationException) {
        throw ce
    } catch (_: Throwable) {
        null
    } ?: return null
    val blurred = withContext(Dispatchers.Default) {
        try {
            val srcBitmap = result.image.toBitmap()
            val readable = if (srcBitmap.config == Bitmap.Config.HARDWARE) {
                srcBitmap.copy(Bitmap.Config.ARGB_8888, false)
            } else {
                srcBitmap
            }
            val w = readable.width
            val h = readable.height
            if (w <= 0 || h <= 0) {
                if (readable !== srcBitmap) readable.recycle()
                null
            } else {
                val pixels = IntArray(w * h)
                readable.getPixels(pixels, 0, w, 0, 0, w, h)
                if (readable !== srcBitmap) readable.recycle()
                blurBackdropPixels(pixels, w, h)
                // Fresh bitmap: never mutate a bitmap Coil may still hold
                val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                out.setPixels(pixels, 0, w, 0, 0, w, h)
                out.asImageBitmap()
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    } ?: return null

    backdropCache.put(cacheKey, blurred)
    if (liveStamp != null) backdropLocalStamps[cacheKey] = liveStamp
    return blurred
}

/**
 * Loads a micro-thumbnail of the artwork, executes a 3-pass fast box-blur across raw pixel data,
 * and caches the resulting ImageBitmap in an LRU memory cache.
 *
 * CRITICAL: explicitly specifies allowHardware(false) so bitmap.getPixels() never crashes on Config.HARDWARE.
 */
@Composable
fun rememberArtworkBackdrop(imageUrl: String?, enabled: Boolean = true): ImageBitmap? {
    val context = LocalContext.current
    val invalidationEpoch by backdropInvalidationEpoch.collectAsState()
    val cacheKey = remember(imageUrl) { imageUrl?.takeIf { it.isNotBlank() }?.let { LosslessCoverMapper.toLosslessUrl(it) } }
    // Not keyed by cacheKey: keep previous entry's backdrop until new one is ready (zero-flash gesture switch)
    var image by remember {
        mutableStateOf(if (enabled && cacheKey != null) backdropCache.get(cacheKey) else null)
    }
    LaunchedEffect(cacheKey, enabled, context, invalidationEpoch) {
        if (!enabled || cacheKey == null) {
            image = null
            return@LaunchedEffect
        }
        val isLocal = CoverGlowCache.isLocalFilePath(imageUrl)
        val cached = backdropCache.get(cacheKey)
        if (cached != null && !isLocal) {
            image = cached
            return@LaunchedEffect
        }
        // Assign even on failure: a broken/offline backdrop must not keep
        // showing the previous entry's blurred cover permanently.
        val fresh = prefetchArtworkBackdrop(context, imageUrl)
        image = fresh
    }

    // No artwork / disabled: never render previous entry's backdrop for a frame
    if (!enabled || cacheKey == null) return null
    // Frame-0 cache hit on gesture switch: sibling preview may have loaded the new
    // backdrop while this instance still holds the previous entry's bitmap in state.
    // Returning the cached bitmap synchronously avoids a one-frame old-backdrop flash.
    backdropCache.get(cacheKey)?.let { return it }
    return image
}

/**
 * Full-screen backdrop canvas rendering the blurred ImageBitmap with a gentle vertical scrim.
 * Renders directly without crossfade so sibling hand-off matches SiblingDetailPreview 1:1 with zero flash.
 */
@Composable
fun ArtworkBackdrop(
    image: ImageBitmap?,
    modifier: Modifier = Modifier,
    alignment: Alignment = Alignment.Center,
    fadeInFirstImage: Boolean = false
) {
    // First bitmap fades in instead of popping (white/grey wash on open when a
    // light cover is the backdrop). Later bitmap swaps stay instant so sibling
    // swipe handoff is unchanged.
    val firstImageAlpha = remember { Animatable(if (fadeInFirstImage) 0f else 1f) }
    var hasShownImage by remember { mutableStateOf(false) }
    LaunchedEffect(image, fadeInFirstImage) {
        if (image != null) {
            if (fadeInFirstImage && !hasShownImage) {
                hasShownImage = true
                firstImageAlpha.animateTo(1f, tween(200))
            } else {
                hasShownImage = true
                firstImageAlpha.snapTo(1f)
            }
        }
    }
    Box(modifier = modifier.fillMaxSize().background(AmoledBlack)) {
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = null,
                alignment = alignment,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    alpha = firstImageAlpha.value
                }
            )
        }
        Box(Modifier.fillMaxSize().background(backdropScrim))
    }
}

/**
 * Direct pixel alpha masking using a 17-stop quintic smoothstep curve and DstIn compositing.
 * Feathers the lower portion of the hero banner directly into the blurred background canvas
 * with zero top/side shading and zero vignette.
 */
fun Modifier.featherArtwork(startYRatio: Float = 0.58f): Modifier = graphicsLayer {
    compositingStrategy = CompositingStrategy.Offscreen
}.drawWithCache {
    val fade = Brush.verticalGradient(
        colorStops = Array(17) { index ->
            val t = index / 16f
            val progress = t * t * t * (t * (t * 6f - 15f) + 10f)
            t to Color.Black.copy(alpha = 1f - progress)
        },
        startY = size.height * startYRatio,
        endY = size.height
    )
    onDrawWithContent {
        drawContent()
        drawRect(fade, blendMode = BlendMode.DstIn)
    }
}

/**
 * High-performance 3-pass box blur across raw pixel arrays in linear time O(N).
 */
internal fun blurBackdropPixels(pixels: IntArray, width: Int, height: Int) {
    require(width > 0 && height > 0 && pixels.size == width * height)
    val scratch = IntArray(pixels.size)
    val radius = (minOf(width, height) / 12).coerceAtLeast(2)
    repeat(3) {
        blurBackdropPass(pixels, scratch, width, height, radius, horizontal = true)
        blurBackdropPass(scratch, pixels, width, height, radius, horizontal = false)
    }
}

private fun blurBackdropPass(
    source: IntArray,
    target: IntArray,
    width: Int,
    height: Int,
    radius: Int,
    horizontal: Boolean
) {
    val length = if (horizontal) width else height
    val lines = if (horizontal) height else width
    val stride = if (horizontal) 1 else width
    val count = radius * 2 + 1

    repeat(lines) { line ->
        val start = if (horizontal) line * width else line
        var alpha = 0
        var red = 0
        var green = 0
        var blue = 0
        for (offset in -radius..radius) {
            val pixel = source[start + offset.coerceIn(0, length - 1) * stride]
            alpha += pixel ushr 24
            red += (pixel ushr 16) and 255
            green += (pixel ushr 8) and 255
            blue += pixel and 255
        }
        repeat(length) { position ->
            target[start + position * stride] = ((alpha / count) shl 24) or
                ((red / count) shl 16) or ((green / count) shl 8) or (blue / count)
            val leaving = source[start + (position - radius).coerceAtLeast(0) * stride]
            val entering = source[start + (position + radius + 1).coerceAtMost(length - 1) * stride]
            alpha += (entering ushr 24) - (leaving ushr 24)
            red += ((entering ushr 16) and 255) - ((leaving ushr 16) and 255)
            green += ((entering ushr 8) and 255) - ((leaving ushr 8) and 255)
            blue += (entering and 255) - (leaving and 255)
        }
    }
}
