package com.omnitrack.app.ui.screens.reader

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/**
 * Inline speech-bubble footnote tooltip anchored directly above (or below) the tapped
 * superscript/footnote link:
 * Warm pastel yellow (#F3E68F), 5dp corners, dark charcoal serif text (#1A1A1A),
 * bold uppercase header + blank line + regular serif body, with caret aligned to anchorOffset.x.
 */
@Composable
fun ReaderFootnotePopover(
    label: String,
    bodyText: String,
    anchorOffset: Offset? = null,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cardBg = Color(0xFFF3E68F)
    val inkColor = Color(0xFF1A1A1A)
    val headerText = remember(label) {
        val clean = label.trim()
        when {
            clean.isBlank() -> "[NOTE]"
            clean.startsWith("[") && clean.endsWith("]") -> clean.uppercase()
            else -> "[${clean.uppercase()}]"
        }
    }
    val density = LocalDensity.current
    var cardHeightPx by remember { mutableIntStateOf(with(density) { 140.dp.roundToPx() }) }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            )
    ) {
        val screenWidthPx = with(density) { maxWidth.toPx() }
        val screenHeightPx = with(density) { maxHeight.toPx() }
        val sidePadPx = with(density) { 18.dp.toPx() }
        val caretW = with(density) { 16.dp.toPx() }
        val caretH = with(density) { 9.dp.toPx() }
        val topSafePx = with(density) { 36.dp.toPx() }
        val bottomSafePx = with(density) { 48.dp.toPx() }

        val anchorX = anchorOffset?.x ?: (sidePadPx + with(density) { 36.dp.toPx() })
        val anchorY = anchorOffset?.y ?: (screenHeightPx * 0.5f)
        val placeAbove = (anchorY - cardHeightPx - caretH) >= topSafePx
        val yPx = if (placeAbove) {
            (anchorY - cardHeightPx - caretH - with(density) { 4.dp.toPx() })
                .coerceIn(topSafePx, (screenHeightPx - cardHeightPx - caretH - bottomSafePx).coerceAtLeast(topSafePx))
        } else {
            (anchorY + with(density) { 24.dp.toPx() })
                .coerceIn(topSafePx, (screenHeightPx - cardHeightPx - caretH - bottomSafePx).coerceAtLeast(topSafePx))
        }
        val caretStartPx = (anchorX - sidePadPx - caretW / 2f)
            .coerceIn(with(density) { 14.dp.toPx() }, (screenWidthPx - sidePadPx * 2f - caretW - with(density) { 14.dp.toPx() }).coerceAtLeast(14f))
        val caretStartDp = with(density) { caretStartPx.toDp() }

        Column(
            modifier = Modifier
                .offset { IntOffset(0, yPx.roundToInt()) }
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
        ) {
            if (!placeAbove) {
                Canvas(
                    modifier = Modifier
                        .padding(start = caretStartDp)
                        .size(width = 16.dp, height = 9.dp)
                ) {
                    val path = Path().apply {
                        moveTo(size.width / 2f, 0f)
                        lineTo(size.width, size.height)
                        lineTo(0f, size.height)
                        close()
                    }
                    drawPath(path, color = cardBg)
                }
            }

            Surface(
                shape = RoundedCornerShape(5.dp),
                color = cardBg,
                shadowElevation = 12.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .onSizeChanged { if (it.height > 0) cardHeightPx = it.height }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss
                    )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 16.dp)
                ) {
                    Text(
                        text = headerText,
                        color = inkColor,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Serif
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = bodyText,
                        color = inkColor,
                        fontSize = 15.sp,
                        lineHeight = 23.sp,
                        fontFamily = FontFamily.Serif
                    )
                }
            }

            if (placeAbove) {
                Canvas(
                    modifier = Modifier
                        .padding(start = caretStartDp)
                        .size(width = 16.dp, height = 9.dp)
                ) {
                    val path = Path().apply {
                        moveTo(0f, 0f)
                        lineTo(size.width, 0f)
                        lineTo(size.width / 2f, size.height)
                        close()
                    }
                    drawPath(path, color = cardBg)
                }
            }
        }
    }
}
