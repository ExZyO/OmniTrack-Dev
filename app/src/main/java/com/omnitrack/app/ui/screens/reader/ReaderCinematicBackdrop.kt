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
 * across all Reader submenus (Book Info, Contents/Bookmarks/Highlights/Art, Search,
 * Typography, and Auto-Scroll), while keeping the actual reading canvas pure #000000.
 */
@Composable
fun ReaderCinematicBackdrop(
    coverModel: String?,
    modifier: Modifier = Modifier,
    topAlpha: Float = 0.42f,
    content: @Composable BoxScope.() -> Unit
) {
    val backdropBitmap = rememberArtworkBackdrop(imageUrl = coverModel, enabled = !coverModel.isNullOrBlank())

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        if (backdropBitmap != null) {
            Image(
                bitmap = backdropBitmap,
                contentDescription = null,
                alignment = Alignment.TopCenter,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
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
