package com.omnitrack.app.ui.screens.reader

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import com.omnitrack.app.ui.components.rememberArtworkBackdrop

/**
 * Renders the Details-style blurred cover backdrop fading cleanly into pure OLED black
 * across all Reader & Audiobook submenus while keeping the actual reading canvas pure #000000.
 *
 * Set [fillMaxSize] = `false` for bottom sheets so the backdrop matches the sheet's natural
 * height instead of stretching full-screen and colliding with the status bar / camera cutout.
 */
@Composable
fun ReaderCinematicBackdrop(
    coverModel: String?,
    modifier: Modifier = Modifier,
    topAlpha: Float = 0.42f,
    fillMaxSize: Boolean = true,
    content: @Composable BoxScope.() -> Unit
) {
    val backdropBitmap = rememberArtworkBackdrop(imageUrl = coverModel, enabled = !coverModel.isNullOrBlank())

    Box(
        modifier = modifier
            .then(if (fillMaxSize) Modifier.fillMaxSize() else Modifier)
            .background(Color.Black)
    ) {
        if (backdropBitmap != null) {
            Image(
                bitmap = backdropBitmap,
                contentDescription = null,
                alignment = Alignment.TopCenter,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize()
            )
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to Color.Black.copy(alpha = 1f - topAlpha),
                            0.35f to Color.Black.copy(alpha = 0.82f),
                            0.72f to Color.Black.copy(alpha = 0.96f),
                            1.0f to Color.Black
                        )
                    )
            )
        }
        content()
    }
}
