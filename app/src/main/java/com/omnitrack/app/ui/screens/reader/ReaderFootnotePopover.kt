package com.omnitrack.app.ui.screens.reader

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

private val LEADING_NOTE_NUM_REGEX = Regex("""^(\[?\d{1,4}\]?\.?|\*|†)\s+""")

/**
 * Adaptive book footnote / endnote pop-up card (kept separate from personal user Notes):
 * - Warm light-yellow (#F3E68F) card with high-contrast charcoal serif text (#1A1A1A)
 * - Header with bold footnote number/symbol on the left and a crisp blue OPEN button on the right
 *   (tapping either the bold number or OPEN jumps directly to where the note lives in the ebook)
 * - Short notes anchor directly above/below the tapped symbol with a pointer caret
 * - Long notes open as a tall scrollable bottom overlay card (up to 75% screen height)
 *   leaving the reader footer visible at the bottom edge.
 */
@Composable
fun ReaderFootnotePopover(
    label: String,
    bodyText: String,
    anchorOffset: Offset? = null,
    onOpenFullNote: (() -> Unit)? = null,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cardBg = Color(0xFFF3E68F)
    val inkColor = Color(0xFF1A1A1A)
    val openLinkBlue = Color(0xFF1A73E8)
    val headerText = remember(label) {
        val clean = label.trim()
        if (clean.isBlank()) "Note" else clean
    }
    val formattedBody: AnnotatedString = remember(bodyText, onOpenFullNote) {
        buildAnnotatedString {
            append(bodyText)
            val m = LEADING_NOTE_NUM_REGEX.find(bodyText)
            if (m != null && onOpenFullNote != null) {
                val numGroup = m.groups[1]
                if (numGroup != null) {
                    addStyle(
                        SpanStyle(
                            color = openLinkBlue,
                            textDecoration = TextDecoration.Underline,
                            fontWeight = FontWeight.Medium
                        ),
                        start = numGroup.range.first,
                        end = numGroup.range.last + 1
                    )
                }
            }
        }
    }
    val isLongNote = bodyText.length > 260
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
        val maxLongHeightDp = maxHeight * 0.75f

        if (isLongNote) {
            Surface(
                shape = RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp, bottomStart = 6.dp, bottomEnd = 6.dp),
                color = cardBg,
                shadowElevation = 16.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 10.dp, bottom = 38.dp)
                    .heightIn(max = maxLongHeightDp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = headerText,
                            color = inkColor,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Serif,
                            modifier = Modifier
                                .then(
                                    if (onOpenFullNote != null) {
                                        Modifier.clickable { onOpenFullNote() }
                                    } else Modifier
                                )
                                .padding(end = 12.dp, top = 2.dp, bottom = 2.dp)
                        )
                        if (onOpenFullNote != null) {
                            Text(
                                text = "OPEN",
                                color = openLinkBlue,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .clickable { onOpenFullNote() }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                    HorizontalDivider(color = inkColor.copy(alpha = 0.14f))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 18.dp, vertical = 14.dp)
                    ) {
                        Text(
                            text = formattedBody,
                            color = inkColor,
                            fontSize = 15.5.sp,
                            lineHeight = 24.sp,
                            fontFamily = FontFamily.Serif
                        )
                    }
                }
            }
        } else {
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

                val maxShortHeightDp = (maxHeight * 0.46f)
                    .coerceIn(160.dp, 340.dp)
                    .coerceAtMost((maxHeight - 96.dp).coerceAtLeast(136.dp))
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = cardBg,
                    shadowElevation = 12.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = maxShortHeightDp)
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
                            .padding(horizontal = 18.dp, vertical = 14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = headerText,
                                color = inkColor,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Serif,
                                modifier = Modifier
                                    .then(
                                        if (onOpenFullNote != null) {
                                            Modifier.clickable { onOpenFullNote() }
                                        } else Modifier
                                    )
                                    .padding(end = 12.dp, top = 2.dp, bottom = 2.dp)
                            )
                            if (onOpenFullNote != null) {
                                Text(
                                    text = "OPEN",
                                    color = openLinkBlue,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .clickable { onOpenFullNote() }
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f, fill = false)
                                .verticalScroll(rememberScrollState())
                        ) {
                            Text(
                                text = formattedBody,
                                color = inkColor,
                                fontSize = 15.sp,
                                lineHeight = 23.sp,
                                fontFamily = FontFamily.Serif
                            )
                        }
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
}
