package com.omnitrack.app.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade

/**
 * Renders an artwork title logo (Nuvio style) when enabled and available,
 * smoothly crossfading from the styled fallback text without layout jumps.
 */
@Composable
fun HeroLogoOrTitle(
    title: String,
    logoUrl: String?,
    showLogoArt: Boolean,
    modifier: Modifier = Modifier,
    maxLogoHeight: Dp = 64.dp,
    maxLogoWidthFraction: Float = 0.86f,
    alignment: Alignment = Alignment.CenterStart,
    titleContent: @Composable () -> Unit
) {
    val activeLogoUrl = logoUrl?.takeIf { showLogoArt && it.isNotBlank() }
    var logoLoaded by remember(activeLogoUrl) { mutableStateOf(false) }
    var logoFailed by remember(activeLogoUrl) { mutableStateOf(false) }

    val showLogo = activeLogoUrl != null && !logoFailed
    val logoAlpha by animateFloatAsState(
        targetValue = if (showLogo && logoLoaded) 1f else 0f,
        animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
        label = "heroLogoAlpha"
    )
    val textAlpha by animateFloatAsState(
        targetValue = if (showLogo && logoLoaded) 0f else 1f,
        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
        label = "heroTextAlpha"
    )

    Box(
        modifier = modifier.animateContentSize(
            animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing)
        ),
        contentAlignment = alignment
    ) {
        if (!showLogo || !logoLoaded) {
            Box(modifier = Modifier.graphicsLayer { alpha = textAlpha }) {
                titleContent()
            }
        }
        if (showLogo && activeLogoUrl != null) {
            val context = LocalContext.current
            val request = remember(activeLogoUrl, context) {
                ImageRequest.Builder(context)
                    .data(activeLogoUrl)
                    .crossfade(false)
                    .build()
            }
            AsyncImage(
                model = request,
                contentDescription = title,
                contentScale = ContentScale.Fit,
                alignment = alignment,
                onSuccess = { logoLoaded = true },
                onError = { logoFailed = true },
                modifier = Modifier
                    .fillMaxWidth(maxLogoWidthFraction)
                    .heightIn(max = maxLogoHeight)
                    .graphicsLayer { alpha = logoAlpha }
            )
        }
    }
}
