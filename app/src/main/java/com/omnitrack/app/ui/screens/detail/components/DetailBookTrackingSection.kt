package com.omnitrack.app.ui.screens.detail.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.db.entity.BookEntryEntity
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.BookDetailMeta
import com.omnitrack.app.data.model.BookEntryType
import com.omnitrack.app.data.model.BookFormat
import com.omnitrack.app.data.model.BookTrackingMode
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.TextSecondary
import java.util.Locale
import kotlin.math.roundToInt

@Composable
private fun BookProgressDialog(
    activeMode: BookTrackingMode,
    unitLabelSingular: String = "page",
    unitLabelPlural: String = "pages",
    currentProgress: Double,
    currentAudioMins: Int,
    totalPages: Double?,
    totalAudioMins: Int?,
    onUpdateAudioMinutes: (Int, Int?) -> Unit,
    onSetProgressExact: (Double, Double?) -> Unit,
    onDismiss: () -> Unit
) {
    var primaryInput by remember(activeMode, currentProgress, currentAudioMins, totalPages) {
        mutableStateOf(
            when (activeMode) {
                BookTrackingMode.AUDIO_MINUTES -> (currentAudioMins / 60).toString()
                BookTrackingMode.PERCENT -> {
                    val pct = if (totalPages != null && totalPages > 0.0) {
                        ((currentProgress / totalPages) * 100.0).roundToInt().coerceIn(0, 100)
                    } else currentProgress.roundToInt().coerceIn(0, 100)
                    pct.toString()
                }
                BookTrackingMode.PAGES -> currentProgress.toInt().toString()
            }
        )
    }
    var secondaryInput by remember(activeMode, currentAudioMins, totalPages) {
        mutableStateOf(
            when (activeMode) {
                BookTrackingMode.AUDIO_MINUTES -> (currentAudioMins % 60).toString()
                else -> totalPages?.toInt()?.toString().orEmpty()
            }
        )
    }
    var tertiaryInput by remember(totalAudioMins) {
        mutableStateOf(totalAudioMins?.let { String.format(Locale.US, "%.1f", it / 60.0) }.orEmpty())
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF141417),
        title = {
            Text(
                text = when (activeMode) {
                    BookTrackingMode.AUDIO_MINUTES -> "Update Audiobook Time"
                    BookTrackingMode.PERCENT -> "Set Progress (%)"
                    BookTrackingMode.PAGES -> "Update ${unitLabelSingular.replaceFirstChar { it.uppercase() }} Progress"
                },
                color = Color.White,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = primaryInput,
                    onValueChange = { primaryInput = it },
                    label = {
                        Text(
                            when (activeMode) {
                                BookTrackingMode.AUDIO_MINUTES -> "Hours listened"
                                BookTrackingMode.PERCENT -> "Percentage (0–100)"
                                BookTrackingMode.PAGES -> "Current $unitLabelSingular"
                            }
                        )
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White, focusedBorderColor = AccentGold, unfocusedBorderColor = Color.White.copy(alpha = 0.25f))
                )
                OutlinedTextField(
                    value = secondaryInput,
                    onValueChange = { secondaryInput = it },
                    label = {
                        Text(
                            when (activeMode) {
                                BookTrackingMode.AUDIO_MINUTES -> "Minutes (0–59)"
                                else -> "Total $unitLabelPlural (optional)"
                            }
                        )
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White, focusedBorderColor = AccentGold, unfocusedBorderColor = Color.White.copy(alpha = 0.25f))
                )
                if (activeMode == BookTrackingMode.AUDIO_MINUTES) {
                    OutlinedTextField(
                        value = tertiaryInput,
                        onValueChange = { tertiaryInput = it },
                        label = { Text("Total audiobook hours (optional)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White, focusedBorderColor = AccentGold, unfocusedBorderColor = Color.White.copy(alpha = 0.25f))
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    when (activeMode) {
                        BookTrackingMode.AUDIO_MINUTES -> {
                            val h = primaryInput.trim().toIntOrNull()?.coerceAtLeast(0) ?: 0
                            val m = secondaryInput.trim().toIntOrNull()?.coerceIn(0, 59) ?: 0
                            val totM = tertiaryInput.trim().toDoubleOrNull()?.takeIf { it > 0 }?.let { (it * 60.0).roundToInt() }
                            onUpdateAudioMinutes(h * 60 + m, totM)
                        }
                        else -> {
                            val v = primaryInput.trim().toDoubleOrNull() ?: 0.0
                            val t = secondaryInput.trim().toDoubleOrNull()?.takeIf { it > 0 }
                            onSetProgressExact(v, t)
                        }
                    }
                    onDismiss()
                }
            ) { Text("Save", color = AccentGold, fontWeight = FontWeight.Bold) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = Color.White.copy(alpha = 0.65f)) }
        }
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DetailBookTrackingSection(
    item: MediaItemEntity,
    bookDetailMeta: BookDetailMeta,
    entries: List<BookEntryEntity>,
    onStepProgress: (Int) -> Unit,
    onSetProgressExact: (Double, Double?) -> Unit,
    onSwitchMode: (BookTrackingMode) -> Unit,
    onUpdateFormat: (BookFormat) -> Unit,
    onUpdateAudioMinutes: (Int, Int?) -> Unit,
    onToggleEntryCompleted: (BookEntryEntity) -> Unit,
    onAddEntry: (String, BookEntryType) -> Unit,
    onOpenEntryDetail: (BookEntryEntity) -> Unit,
    progressUnitOverride: String? = null,
    onSelectProgressUnit: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val activeMode = remember(item.bookTrackingMode) { BookTrackingMode.fromName(item.bookTrackingMode) }
    val activeFormat = remember(item.bookFormat) { BookFormat.fromName(item.bookFormat) }
    val activeUnit = remember(progressUnitOverride) {
        when (progressUnitOverride?.uppercase()?.trim()) {
            "CHAPTERS" -> "CHAPTERS"
            "VOLUMES" -> "VOLUMES"
            else -> "PAGES"
        }
    }
    val unitLabelSingular = when (activeUnit) { "CHAPTERS" -> "chapter"; "VOLUMES" -> "volume"; else -> "page" }
    val unitLabelPlural = when (activeUnit) { "CHAPTERS" -> "chapters"; "VOLUMES" -> "volumes"; else -> "pages" }
    val unitAbbrev = when (activeUnit) { "CHAPTERS" -> "ch"; "VOLUMES" -> "vol"; else -> "pg" }
    var showProgressDialog by remember { mutableStateOf(false) }
    var showAddEntryDialog by remember { mutableStateOf(false) }
    var showUnitMenu by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current

    val totalPages = item.totalProgress?.takeIf { it > 0.0 } ?: bookDetailMeta.pageCount?.toDouble()
    val totalAudioMins = item.bookTotalAudioMinutes ?: bookDetailMeta.audioDurationMinutes
    val currentAudioMins = item.bookAudioMinutes ?: 0

    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BookTrackingMode.entries.forEach { mode ->
                val selected = activeMode == mode
                val tabLabel = if (mode == BookTrackingMode.PAGES) unitLabelPlural.replaceFirstChar { it.uppercase() } else mode.label
                Box {
                    Column(
                        modifier = Modifier
                            .width(IntrinsicSize.Max)
                            .combinedClickable(
                                onClick = { onSwitchMode(mode) },
                                onLongClick = if (mode == BookTrackingMode.PAGES && onSelectProgressUnit != null) {
                                    {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        showUnitMenu = true
                                    }
                                } else null
                            ),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(text = tabLabel, color = if (selected) Color.White else TextSecondary, fontSize = 13.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
                        Spacer(modifier = Modifier.height(5.dp))
                        Box(modifier = Modifier.fillMaxWidth().height(2.dp).background(if (selected) AccentGold else Color.Transparent))
                    }
                    if (mode == BookTrackingMode.PAGES && onSelectProgressUnit != null) {
                        DropdownMenu(expanded = showUnitMenu, onDismissRequest = { showUnitMenu = false }, containerColor = Color(0xFF1A1A1E)) {
                            listOf("PAGES" to "Pages", "CHAPTERS" to "Chapters", "VOLUMES" to "Volumes").forEach { (key, label) ->
                                DropdownMenuItem(
                                    text = { Text(text = label, color = if (activeUnit == key) AccentGold else Color.White, fontWeight = if (activeUnit == key) FontWeight.Bold else FontWeight.Medium) },
                                    onClick = {
                                        showUnitMenu = false
                                        onSelectProgressUnit(key)
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        BookProgressHeroAndBar(
            activeMode = activeMode,
            activeUnit = activeUnit,
            unitLabelSingular = unitLabelSingular,
            unitLabelPlural = unitLabelPlural,
            unitAbbrev = unitAbbrev,
            currentProgress = item.currentProgress,
            totalPages = totalPages,
            currentAudioMins = currentAudioMins,
            totalAudioMins = totalAudioMins,
            onOpenDialog = { showProgressDialog = true },
            onStepProgress = onStepProgress
        )

        BookSpecsAndFormatStrip(
            bookDetailMeta = bookDetailMeta,
            activeFormat = activeFormat,
            activeMode = activeMode,
            activeUnit = activeUnit,
            unitAbbrev = unitAbbrev,
            totalPages = totalPages,
            totalAudioMins = totalAudioMins,
            bookTranslator = item.bookTranslator,
            onUpdateFormat = onUpdateFormat
        )

        BookPartsChecklistSection(
            entries = entries,
            onShowAddEntry = { showAddEntryDialog = true },
            onOpenEntryDetail = onOpenEntryDetail,
            onToggleEntryCompleted = onToggleEntryCompleted
        )
    }

    if (showProgressDialog) {
        BookProgressDialog(
            activeMode = activeMode,
            unitLabelSingular = unitLabelSingular,
            unitLabelPlural = unitLabelPlural,
            currentProgress = item.currentProgress,
            currentAudioMins = currentAudioMins,
            totalPages = totalPages,
            totalAudioMins = totalAudioMins,
            onUpdateAudioMinutes = onUpdateAudioMinutes,
            onSetProgressExact = onSetProgressExact,
            onDismiss = { showProgressDialog = false }
        )
    }

    if (showAddEntryDialog) {
        var newEntryTitle by remember { mutableStateOf("") }
        var newEntryType by remember { mutableStateOf(BookEntryType.BOOK_PART) }
        AlertDialog(
            onDismissRequest = { showAddEntryDialog = false },
            containerColor = Color(0xFF141417),
            title = { Text("Add Book Section / Reread", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = newEntryTitle,
                        onValueChange = { newEntryTitle = it },
                        label = { Text("Title (e.g. Canto IV, Book II, Reread #2)") },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White, focusedBorderColor = AccentGold, unfocusedBorderColor = Color.White.copy(alpha = 0.25f))
                    )
                    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        BookEntryType.entries.forEach { t ->
                            val sel = newEntryType == t
                            Text(
                                text = t.label,
                                fontSize = 12.sp,
                                fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                color = if (sel) AccentGold else Color.White.copy(alpha = 0.55f),
                                modifier = Modifier.clickable { newEntryType = t }.padding(vertical = 4.dp)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (newEntryTitle.isNotBlank()) onAddEntry(newEntryTitle, newEntryType)
                        showAddEntryDialog = false
                    }
                ) { Text("Add", color = AccentGold, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showAddEntryDialog = false }) { Text("Cancel", color = Color.White.copy(alpha = 0.65f)) }
            }
        )
    }
}
