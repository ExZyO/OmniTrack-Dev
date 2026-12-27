package com.omnitrack.app.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.ui.theme.OnAccentColor
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary

@Composable
internal fun LiveMockupBackdrop(
    isSolidBlack: Boolean,
    isCenteredCover: Boolean,
    accent: Color,
    variant: Color,
    dissolveTarget: Color
) {
    if (!isSolidBlack) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            variant.copy(alpha = 0.42f),
                            accent.copy(alpha = 0.24f),
                            Color.Transparent
                        ),
                        center = Offset(120f, 90f),
                        radius = 420f
                    )
                )
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            accent.copy(alpha = 0.34f),
                            variant.copy(alpha = 0.18f),
                            Color.Transparent
                        ),
                        center = Offset(700f, 220f),
                        radius = 480f
                    )
                )
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.24f))
        )
    }

    if (!isCenteredCover) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(144.dp)
        ) {
            AnimeArtworkCanvas(modifier = Modifier.fillMaxSize())
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.15f to Color.Transparent,
                            0.60f to dissolveTarget.copy(alpha = 0.58f),
                            1.00f to dissolveTarget
                        )
                    )
            )
        }
    } else {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(126.dp)
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            accent.copy(alpha = 0.22f),
                            variant.copy(alpha = 0.14f),
                            Color.Transparent
                        ),
                        radius = 260f
                    )
                )
        )
    }
}

@Composable
internal fun LiveMockupPosterOverlay(
    isCenteredCover: Boolean,
    posterAlpha: Float,
    posterTranslateY: Dp,
    accent: Color,
    variant: Color,
    modifier: Modifier = Modifier
) {
    val boxMod = if (isCenteredCover) {
        modifier
            .padding(top = 18.dp)
            .graphicsLayer { alpha = posterAlpha }
            .width(60.dp)
            .height(90.dp)
    } else {
        modifier
            .padding(start = 16.dp, top = 58.dp)
            .graphicsLayer {
                alpha = posterAlpha
                translationY = posterTranslateY.toPx()
            }
            .width(54.dp)
            .height(80.dp)
    }
    Box(
        modifier = boxMod
            .clip(RoundedCornerShape(8.dp))
            .background(
                Brush.linearGradient(
                    listOf(variant.copy(alpha = 0.85f), accent.copy(alpha = 0.90f))
                )
            )
            .border(0.8.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(8.dp))
            .shadow(elevation = 10.dp, shape = RoundedCornerShape(8.dp)),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = if (isCenteredCover) "COVER" else "POSTER",
            color = OnAccentColor,
            fontSize = 9.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 0.5.sp
        )
    }
}

@Composable
internal fun LiveMockupTitleBlock(
    isClassic: Boolean,
    titlePaddingStart: Dp,
    modifier: Modifier = Modifier
) {
    val isCenteredText = !isClassic
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 50.dp)
            .padding(start = titlePaddingStart, end = 16.dp),
        horizontalAlignment = if (isCenteredText) Alignment.CenterHorizontally else Alignment.Start
    ) {
        Text(
            text = "Cyberpunk: Edgerunners",
            color = TextPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
            textAlign = if (isCenteredText) TextAlign.Center else TextAlign.Start
        )
        Text(
            text = "ANIME \u00B7 2022 \u00B7 STUDIO TRIGGER",
            color = TextSecondary,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.5.sp,
            textAlign = if (isCenteredText) TextAlign.Center else TextAlign.Start
        )
    }
}

@Composable
internal fun LiveMockupStatsFooter(
    accent: Color,
    bottomRowBg: Color,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .drawBehind {
                val strokeW = 0.8.dp.toPx()
                drawLine(
                    Color.White.copy(alpha = 0.08f),
                    Offset(0f, 0f),
                    Offset(size.width, 0f),
                    strokeWidth = strokeW
                )
            }
            .background(bottomRowBg)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.2f)),
                contentAlignment = Alignment.Center
            ) {
                Text("+1", color = accent, fontSize = 9.sp, fontWeight = FontWeight.Black)
            }
            Text("10 / 10 EP", color = TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(accent)
            )
            Text("COMPLETED", color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Star,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(12.dp)
            )
            Text("9.5", color = TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
    }
}
