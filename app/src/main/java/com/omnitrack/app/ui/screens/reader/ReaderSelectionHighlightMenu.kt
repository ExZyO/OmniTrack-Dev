package com.omnitrack.app.ui.screens.reader

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.db.entity.ReaderHighlightEntity
import kotlin.math.roundToInt

private val PRESET_HIGHLIGHT_COLORS = listOf(
    0xFFA65C9C.toInt(), // Muted Plum
    0xFF4A90A4.toInt(), // Muted Slate Cyan
    0xFFB86B5A.toInt(), // Muted Terracotta
    0xFF5C946E.toInt(), // Muted Sage Green
    0xFFAD9654.toInt()  // Muted Warm Ochre
)

private data class WordRange(val start: Int, val end: Int)

/**
 * 3-tier floating highlight & word-range selection toolbar:
 * - Interactive word-range selector so users can highlight a single word, name, or phrase
 * - Tier 1: Annotation styles (T highlight, U underline, S strikethrough, T~ wavy)
 * - Tier 2: 5 muted color swatches + perfectly centered borderless crisp white '+' (NO circle)
 * - Tier 3: Optional Delete (trash) icon separated by vertical divider + Copy | Highlight | Dict. | Note | More
 */
@Composable
fun ReaderSelectionHighlightMenu(
    paragraphText: String,
    initialStartOffset: Int = 0,
    initialEndOffset: Int = paragraphText.length,
    initialStyle: String = "HIGHLIGHT",
    initialColorArgb: Int = PRESET_HIGHLIGHT_COLORS.first(),
    initialNoteText: String = "",
    onCopy: (selectedText: String) -> Unit,
    onHighlight: (startOffset: Int, endOffset: Int, selectedText: String, style: String, colorArgb: Int) -> Unit,
    onDictionary: (selectedText: String) -> Unit,
    onSaveNote: (startOffset: Int, endOffset: Int, selectedText: String, style: String, colorArgb: Int, noteText: String) -> Unit,
    onShareMore: (selectedText: String) -> Unit,
    onDelete: (() -> Unit)? = null,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val wordRanges = remember(paragraphText) {
        Regex("""\S+""").findAll(paragraphText).map { WordRange(it.range.first, it.range.last + 1) }.toList()
            .ifEmpty { listOf(WordRange(0, paragraphText.length)) }
    }
    val initStartWord = remember(wordRanges, initialStartOffset) {
        wordRanges.indexOfFirst { it.end > initialStartOffset }.coerceAtLeast(0)
    }
    val initEndWord = remember(wordRanges, initialEndOffset) {
        wordRanges.indexOfLast { it.start < initialEndOffset }.coerceIn(initStartWord, wordRanges.lastIndex)
    }

    var wordRangeSlider by remember(wordRanges) {
        mutableStateOf(initStartWord.toFloat()..initEndWord.toFloat())
    }
    val startWordIdx = wordRangeSlider.start.roundToInt().coerceIn(0, wordRanges.lastIndex)
    val endWordIdx = wordRangeSlider.endInclusive.roundToInt().coerceIn(startWordIdx, wordRanges.lastIndex)
    val charStart = wordRanges[startWordIdx].start.coerceIn(0, paragraphText.length)
    val charEnd = wordRanges[endWordIdx].end.coerceIn(charStart, paragraphText.length)
    val selectedSlice = paragraphText.substring(charStart, charEnd)

    var activeStyle by remember { mutableStateOf(if (initialStyle == "SOLID") "HIGHLIGHT" else initialStyle) }
    var activeColorArgb by remember { mutableIntStateOf(initialColorArgb) }
    var showCustomColorPicker by remember { mutableStateOf(false) }
    var showNoteDialog by remember { mutableStateOf(false) }
    var noteDraft by remember { mutableStateOf(initialNoteText) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF1A1A1A))
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
            .padding(vertical = 10.dp)
    ) {
        // Live highlighted preview of exact selected words/phrase
        val previewAnnotated = remember(paragraphText, charStart, charEnd, activeColorArgb) {
            buildAnnotatedString {
                append(paragraphText)
                if (charEnd > charStart) {
                    addStyle(
                        SpanStyle(
                            background = Color(activeColorArgb).copy(alpha = 0.50f),
                            color = Color.White
                        ),
                        start = charStart,
                        end = charEnd
                    )
                }
            }
        }
        Text(
            text = previewAnnotated,
            color = Color.White.copy(alpha = 0.72f),
            fontSize = 13.5.sp,
            lineHeight = 20.sp,
            maxLines = 4,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 4.dp)
        )

        // Word-range adjuster (only shown when paragraph has 2+ words)
        if (wordRanges.size > 1) {
            RangeSlider(
                value = wordRangeSlider,
                onValueChange = { wordRangeSlider = it },
                valueRange = 0f..wordRanges.lastIndex.toFloat(),
                colors = SliderDefaults.colors(
                    thumbColor = Color(0xFF4C8DFF),
                    activeTrackColor = Color(activeColorArgb),
                    inactiveTrackColor = Color.White.copy(alpha = 0.22f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
            )
        }

        HorizontalDivider(color = Color.White.copy(alpha = 0.10f))
        Spacer(Modifier.height(8.dp))

        // Tier 1: 4 crisp white 'T' style toggles
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            StyleToggleButton(
                label = "T",
                active = activeStyle == "HIGHLIGHT",
                decoration = TextDecoration.None,
                isSolid = true,
                onClick = { activeStyle = "HIGHLIGHT" }
            )
            StyleToggleButton(
                label = "T",
                active = activeStyle == "UNDERLINE",
                decoration = TextDecoration.Underline,
                isSolid = false,
                onClick = { activeStyle = "UNDERLINE" }
            )
            StyleToggleButton(
                label = "T",
                active = activeStyle == "STRIKE",
                decoration = TextDecoration.LineThrough,
                isSolid = false,
                onClick = { activeStyle = "STRIKE" }
            )
            StyleToggleButton(
                label = "T~",
                active = activeStyle == "WAVY",
                decoration = TextDecoration.Underline,
                isSolid = false,
                onClick = { activeStyle = "WAVY" }
            )
        }

        Spacer(Modifier.height(10.dp))

        // Tier 2: 5 muted swatches + perfectly centered borderless crisp white '+' (NO circle)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            PRESET_HIGHLIGHT_COLORS.forEach { argb ->
                val selected = activeColorArgb == argb
                Box(
                    modifier = Modifier
                        .size(width = 36.dp, height = 22.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(Color(argb))
                        .then(
                            if (selected) Modifier.border(2.dp, Color.White, RoundedCornerShape(11.dp))
                            else Modifier
                        )
                        .clickable { activeColorArgb = argb }
                )
            }
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clickable { showCustomColorPicker = true },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = "Custom color",
                    tint = Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        HorizontalDivider(color = Color.White.copy(alpha = 0.14f))

        // Tier 3: Optional Delete icon + vertical divider + Copy | Highlight | Dict. | Note | More
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp, start = 6.dp, end = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (onDelete != null) {
                IconButton(
                    onClick = {
                        onDelete()
                        onDismiss()
                    },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = "Delete highlight",
                        tint = Color.White,
                        modifier = Modifier.size(19.dp)
                    )
                }
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(20.dp)
                        .background(Color.White.copy(alpha = 0.22f))
                )
            }
            HighlightActionLabel("Copy") {
                onCopy(selectedSlice)
                onDismiss()
            }
            HighlightActionLabel("Highlight") {
                onHighlight(charStart, charEnd, selectedSlice, activeStyle, activeColorArgb)
                onDismiss()
            }
            HighlightActionLabel("Dict.") {
                onDictionary(selectedSlice)
                onDismiss()
            }
            HighlightActionLabel("Note") {
                showNoteDialog = true
            }
            HighlightActionLabel("More") {
                onShareMore(selectedSlice)
                onDismiss()
            }
        }
    }

    if (showCustomColorPicker) {
        CustomHighlightColorDialog(
            initialColorArgb = activeColorArgb,
            onDismiss = { showCustomColorPicker = false },
            onConfirm = { picked ->
                activeColorArgb = picked
                showCustomColorPicker = false
            }
        )
    }

    if (showNoteDialog) {
        AlertDialog(
            onDismissRequest = { showNoteDialog = false },
            containerColor = Color(0xFF141414),
            titleContentColor = Color.White,
            textContentColor = Color.White,
            title = { Text("Note", fontWeight = FontWeight.SemiBold) },
            text = {
                Column {
                    Text(
                        text = selectedSlice.take(140),
                        color = Color.White.copy(alpha = 0.8f),
                        fontSize = 12.sp
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = noteDraft,
                        onValueChange = { noteDraft = it },
                        placeholder = { Text("Write your note…", color = Color.White.copy(alpha = 0.5f)) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedBorderColor = Color.White,
                            unfocusedBorderColor = Color.White.copy(alpha = 0.35f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onSaveNote(charStart, charEnd, selectedSlice, activeStyle, activeColorArgb, noteDraft.trim())
                    showNoteDialog = false
                    onDismiss()
                }) {
                    Text("Save", color = Color.White, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showNoteDialog = false }) {
                    Text("Cancel", color = Color.White)
                }
            }
        )
    }
}

@Composable
private fun StyleToggleButton(
    label: String,
    active: Boolean,
    decoration: TextDecoration,
    isSolid: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(if (active) Color.White.copy(alpha = 0.22f) else Color.Transparent)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = Color.White,
            fontSize = 15.sp,
            fontWeight = if (isSolid || active) FontWeight.Bold else FontWeight.Medium,
            textDecoration = decoration
        )
    }
}

@Composable
private fun HighlightActionLabel(label: String, onClick: () -> Unit) {
    Text(
        text = label,
        color = Color.White,
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 8.dp)
    )
}

@Composable
private fun CustomHighlightColorDialog(
    initialColorArgb: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit
) {
    val initColor = Color(initialColorArgb)
    var red by remember { mutableFloatStateOf(initColor.red) }
    var green by remember { mutableFloatStateOf(initColor.green) }
    var blue by remember { mutableFloatStateOf(initColor.blue) }
    val previewColor = Color(red, green, blue, 1f)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF141414),
        titleContentColor = Color.White,
        textContentColor = Color.White,
        title = { Text("Custom Highlight Color", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(42.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(previewColor)
                        .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(10.dp))
                )
                ColorChannelSlider("Red", red) { red = it }
                ColorChannelSlider("Green", green) { green = it }
                ColorChannelSlider("Blue", blue) { blue = it }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(previewColor.toArgb()) }) {
                Text("Apply", color = Color.White, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = Color.White)
            }
        }
    )
}

@Composable
private fun ColorChannelSlider(label: String, value: Float, onValueChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = label,
            color = Color.White,
            fontSize = 12.sp,
            modifier = Modifier.width(46.dp)
        )
        Slider(
            value = value,
            onValueChange = onValueChange,
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = Color.White,
                inactiveTrackColor = Color.White.copy(alpha = 0.25f)
            ),
            modifier = Modifier.weight(1f)
        )
    }
}

/**
 * Floating speech-bubble note popover overlaid cleanly over the reading canvas
 * without dim-masking the screen; auto-dismissed by OmniReaderScreen on scroll.
 */
@Composable
fun ReaderNotePopupCard(
    highlight: ReaderHighlightEntity,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val noteBg = Color(0xFFF3E58D)
    val noteInk = Color(0xFF141414)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(noteBg)
                .clickable { onEdit() }
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Text(
                text = highlight.noteText?.takeIf { it.isNotBlank() } ?: highlight.selectedText,
                color = noteInk,
                fontSize = 15.sp,
                lineHeight = 22.sp,
                fontFamily = FontFamily.Serif
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Edit",
                    color = noteInk.copy(alpha = 0.78f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clickable { onEdit() }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
                Text(
                    text = "Delete",
                    color = noteInk.copy(alpha = 0.78f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clickable {
                            onDelete()
                            onDismiss()
                        }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
                IconButton(onClick = onDismiss, modifier = Modifier.size(24.dp)) {
                    Icon(Icons.Filled.Close, contentDescription = "Close", tint = noteInk, modifier = Modifier.size(16.dp))
                }
            }
        }
        // Subtle downward speech-bubble pointer triangle
        Canvas(modifier = Modifier.size(width = 16.dp, height = 8.dp)) {
            val path = Path().apply {
                moveTo(0f, 0f)
                lineTo(size.width, 0f)
                lineTo(size.width / 2f, size.height)
                close()
            }
            drawPath(path, color = noteBg)
        }
    }
}
