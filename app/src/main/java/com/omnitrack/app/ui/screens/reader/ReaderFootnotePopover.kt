package com.omnitrack.app.ui.screens.reader

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Inline speech-bubble footnote tooltip:
 * Warm pastel yellow (#F3E68F), sharp-subtle 5dp corners, dark charcoal serif text (#1A1A1A),
 * bold uppercase header + blank line + regular serif body, and a downward-pointing caret.
 */
@Composable
fun ReaderFootnotePopover(
    label: String,
    bodyText: String,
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

    Box(
        modifier = modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp),
            horizontalAlignment = Alignment.Start
        ) {
            Surface(
                shape = RoundedCornerShape(5.dp),
                color = cardBg,
                shadowElevation = 12.dp,
                modifier = Modifier
                    .fillMaxWidth()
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
            // Downward-pointing triangle caret anchored cleanly below the left side of the card
            Canvas(
                modifier = Modifier
                    .padding(start = 28.dp)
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
