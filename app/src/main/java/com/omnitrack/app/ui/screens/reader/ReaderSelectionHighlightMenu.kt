package com.omnitrack.app.ui.screens.reader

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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.db.entity.ReaderHighlightEntity

private val PRESET_HIGHLIGHT_COLORS = listOf(
    0xFFA65C9C.toInt(), // Muted Plum
    0xFF4A90A4.toInt(), // Muted Slate Cyan
    0xFFB86B5A.toInt(), // Muted Terracotta
    0xFF5C946E.toInt(), // Muted Sage Green
    0xFFAD9654.toInt()  // Muted Warm Ochre
)

/**
 * 3-tier floating highlight & annotation toolbar:
 * - Tier 1: Annotation styles (Solid Highlight, Straight Underline, Strikethrough, Wavy Underline)
 * - Tier 2: 5 muted circular swatches + perfectly centered borderless crisp white '+' (NO circle)
 * - Tier 3: Copy | Highlight | Dict. | Note | More
 */
@Composable
fun ReaderSelectionHighlightMenu(
    selectedText: String,
    initialStyle: String = "SOLID",
    initialColorArgb: Int = PRESET_HIGHLIGHT_COLORS.first(),
    onCopy: () -> Unit,
    onHighlight: (style: String, colorArgb: Int) -> Unit,
    onDictionary: () -> Unit,
    onSaveNote: (style: String, colorArgb: Int, noteText: String) -> Unit,
    onShareMore: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    var activeStyle by remember { mutableStateOf(initialStyle) }
    var activeColorArgb by remember { mutableIntStateOf(initialColorArgb) }
    var showCustomColorPicker by remember { mutableStateOf(false) }
    var showNoteDialog by remember { mutableStateOf(false) }
    var noteDraft by remember { mutableStateOf("") }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF1A1A1A))
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(14.dp))
            .padding(vertical = 10.dp)
    ) {
        // Tier 1: Clean typographic style toggles
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            StyleToggleButton(
                label = "A",
                active = activeStyle == "SOLID",
                decoration = TextDecoration.None,
                isSolid = true,
                onClick = { activeStyle = "SOLID" }
            )
            StyleToggleButton(
                label = "U",
                active = activeStyle == "UNDERLINE",
                decoration = TextDecoration.Underline,
                isSolid = false,
                onClick = { activeStyle = "UNDERLINE" }
            )
            StyleToggleButton(
                label = "S",
                active = activeStyle == "STRIKE",
                decoration = TextDecoration.LineThrough,
                isSolid = false,
                onClick = { activeStyle = "STRIKE" }
            )
            StyleToggleButton(
                label = "A~",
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
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(Color(argb))
                        .then(
                            if (selected) Modifier.border(2.dp, Color.White, CircleShape)
                            else Modifier
                        )
                        .clickable { activeColorArgb = argb }
                )
            }
            // Borderless, circle-free, perfectly centered '+' icon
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

        // Tier 3: Text Actions
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp, start = 6.dp, end = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            HighlightActionLabel("Copy") {
                onCopy()
                onDismiss()
            }
            HighlightActionLabel("Highlight") {
                onHighlight(activeStyle, activeColorArgb)
                onDismiss()
            }
            HighlightActionLabel("Dict.") {
                onDictionary()
                onDismiss()
            }
            HighlightActionLabel("Note") {
                showNoteDialog = true
            }
            HighlightActionLabel("More") {
                onShareMore()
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
            title = { Text("Add Note", fontWeight = FontWeight.SemiBold) },
            text = {
                Column {
                    Text(
                        text = selectedText.take(140),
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
                    onSaveNote(activeStyle, activeColorArgb, noteDraft.trim())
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
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) Color.White.copy(alpha = 0.2f) else Color.Transparent)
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
            .clip(RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 8.dp)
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
 * Compact floating note preview card shown when tapping an existing highlighted passage.
 * Automatically dismissed by OmniReaderScreen when the user scrolls away.
 */
@Composable
fun ReaderNotePopupCard(
    highlight: ReaderHighlightEntity,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF181818))
            .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(14.dp))
            .padding(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(Color(highlight.colorArgb))
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (!highlight.noteText.isNullOrBlank()) "Highlight Note" else "Highlight",
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "Delete",
                color = Color.White,
                fontSize = 12.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable {
                        onDelete()
                        onDismiss()
                    }
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
            IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Filled.Close, contentDescription = "Close", tint = Color.White, modifier = Modifier.size(18.dp))
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = "\"${highlight.selectedText.take(180)}\"",
            color = Color.White.copy(alpha = 0.85f),
            fontSize = 13.sp
        )
        if (!highlight.noteText.isNullOrBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = highlight.noteText,
                color = Color.White,
                fontSize = 14.sp,
                lineHeight = 20.sp
            )
        }
    }
}
