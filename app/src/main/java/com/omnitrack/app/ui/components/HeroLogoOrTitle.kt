package com.omnitrack.app.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay

/**
 * Renders an artwork title logo (Nuvio pattern) without flashing fallback plain text
 * first while the logo is resolving or decoding.
 */
@Composable
fun HeroLogoOrTitle(
    title: String,
    logoUrl: String?,
    showLogoArt: Boolean,
    isResolvingLogo: Boolean = false,
    slideKey: String = "",
    modifier: Modifier = Modifier,
    maxLogoHeight: Dp = 64.dp,
    maxLogoWidthFraction: Float = 0.86f,
    alignment: Alignment = Alignment.CenterStart,
    titleContent: @Composable () -> Unit
) {
    val activeLogoUrl = logoUrl?.takeIf { showLogoArt && it.isNotBlank() }
    var logoFailed by remember(slideKey, activeLogoUrl) { mutableStateOf(false) }
    var waitTimedOut by remember(slideKey, title, activeLogoUrl) { mutableStateOf(false) }

    LaunchedEffect(slideKey, activeLogoUrl, isResolvingLogo, showLogoArt) {
        if (showLogoArt && activeLogoUrl == null && isResolvingLogo) {
            waitTimedOut = false
            delay(550L)
            waitTimedOut = true
        }
    }

    val showLogo = activeLogoUrl != null && !logoFailed
    val waitingForLogo = showLogoArt && activeLogoUrl == null && isResolvingLogo && !waitTimedOut

    Box(
        modifier = modifier.animateContentSize(
            animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing)
        ),
        contentAlignment = alignment
    ) {
        when {
            showLogo && activeLogoUrl != null -> {
                key(slideKey, activeLogoUrl) {
                    val density = androidx.compose.ui.platform.LocalDensity.current
                    val perf = LocalPerformanceSettings.current
                    val logoW = 720
                    val logoH = with(density) { maxLogoHeight.roundToPx() }.coerceIn(120, 360)
                    val cachedLogoKey = if (activeLogoUrl == com.omnitrack.app.data.preferences.PreferenceManager.cachedLastHeroLogoUrl) {
                        "hero_logo_0:$activeLogoUrl"
                    } else {
                        "hero_logo:$activeLogoUrl"
                    }
                    val slotPlaceholder = remember(activeLogoUrl) {
                        CoverArtworkCacheKeys.getSlotKey(activeLogoUrl)
                    }
                    val request = rememberBoundedArtworkRequest(
                        model = activeLogoUrl,
                        widthPx = logoW,
                        heightPx = logoH,
                        scale = coil3.size.Scale.FIT,
                        allowHardware = perf.hardwareBitmaps,
                        crossfade = false,
                        memoryCacheKey = cachedLogoKey,
                        placeholderMemoryCacheKey = slotPlaceholder
                    )
                    AsyncImage(
                        model = request ?: activeLogoUrl,
                        contentDescription = title,
                        contentScale = ContentScale.Fit,
                        alignment = alignment,
                        onSuccess = { state ->
                            CoverArtworkCacheKeys.recordSlotKey(activeLogoUrl, state.result.memoryCacheKey)
                        },
                        onError = { logoFailed = true },
                        modifier = Modifier
                            .fillMaxWidth(maxLogoWidthFraction)
                            .heightIn(max = maxLogoHeight)
                    )
                }
            }
            waitingForLogo -> {
                Spacer(
                    modifier = Modifier
                        .fillMaxWidth(maxLogoWidthFraction)
                        .height(maxLogoHeight.coerceAtMost(56.dp))
                )
            }
            else -> {
                titleContent()
            }
        }
    }
}
