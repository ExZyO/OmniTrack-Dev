package com.omnitrack.app.ui.screens.detail.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Link
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.db.entity.FanficChapterEntity
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.FanficRating
import com.omnitrack.app.data.model.FanficThreadmarkCategory
import com.omnitrack.app.data.model.FanficWorkStatus
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AccentJade
import com.omnitrack.app.ui.theme.DarkSurfaceCard
import com.omnitrack.app.ui.theme.DarkSurfaceElevated
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary

@Composable
internal fun FanficTrackingDialogsHost(
    item: MediaItemEntity,
    chapters: List<FanficChapterEntity>,
    categoryChapters: List<FanficChapterEntity>,
    rating: FanficRating,
    workStatus: FanficWorkStatus,
    showMetadataEditorDialog: Boolean,
    onDismissMetadataEditor: () -> Unit,
    onUpdateQuickMetadata: (
        currentProgress: Double,
        totalProgress: Double?,
        wordCount: Int?,
        author: String?,
        primaryFandom: String?,
        ratingCode: String,
        workStatus: FanficWorkStatus
    ) -> Unit,
    showJumpChapterDialog: Boolean,
    jumpChapterInput: String,
    onJumpChapterInputChange: (String) -> Unit,
    onDismissJumpChapter: () -> Unit,
    onHighlightChapter: (Int) -> Unit,
    onMarkReadUpTo: (FanficChapterEntity) -> Unit,
    onOpenExternalUrl: (String) -> Unit,
    editingNoteChapter: FanficChapterEntity?,
    onDismissEditNote: () -> Unit,
    onUpdateChapterNote: (FanficChapterEntity, String?, Float?) -> Unit,
    showAddMirrorDialog: Boolean,
    mirrorUrlInput: String,
    onMirrorUrlInputChange: (String) -> Unit,
    onDismissAddMirror: () -> Unit,
    onLinkMirrorUrl: (String) -> Unit,
    showAddChapterDialog: Boolean,
    manualChapNumber: String,
    onManualChapNumberChange: (String) -> Unit,
    manualChapTitle: String,
    onManualChapTitleChange: (String) -> Unit,
    manualChapUrl: String,
    onManualChapUrlChange: (String) -> Unit,
    manualChapCategory: FanficThreadmarkCategory,
    onManualChapCategoryChange: (FanficThreadmarkCategory) -> Unit,
    onDismissAddChapter: () -> Unit,
    onAddManualChapter: (Int, String, String, String?) -> Unit
) {
    if (showMetadataEditorDialog) {
        var curInput by remember(item.currentProgress) { mutableStateOf(item.currentProgress.toInt().toString()) }
        var totInput by remember(item.totalProgress) { mutableStateOf(item.totalProgress?.toInt()?.toString().orEmpty()) }
        var wordsInput by remember(item.fanficWordCount) { mutableStateOf(item.fanficWordCount?.toString().orEmpty()) }
        var authorInput by remember(item.bookAuthor) { mutableStateOf(item.bookAuthor.orEmpty()) }
        var fandomInput by remember(item.fanficPrimaryFandom) { mutableStateOf(item.fanficPrimaryFandom.orEmpty()) }
        var selectedRating by remember(rating) { mutableStateOf(rating) }
        var selectedWorkSt by remember(workStatus) { mutableStateOf(workStatus) }

        AlertDialog(
            onDismissRequest = onDismissMetadataEditor,
            containerColor = DarkSurfaceCard,
            title = {
                Text("Edit Progress & Story Info", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = curInput,
                            onValueChange = { curInput = it.filter { c -> c.isDigit() } },
                            label = { Text("Read Ch.") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = totInput,
                            onValueChange = { totInput = it.filter { c -> c.isDigit() } },
                            label = { Text("Total Ch.") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    OutlinedTextField(
                        value = wordsInput,
                        onValueChange = { wordsInput = it.filter { c -> c.isDigit() } },
                        label = { Text("Total Word Count") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = authorInput,
                        onValueChange = { authorInput = it },
                        label = { Text("Author") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = fandomInput,
                        onValueChange = { fandomInput = it },
                        label = { Text("Primary Fandom") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("Rating", color = TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FanficRating.entries.forEach { r ->
                            val sel = selectedRating == r
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (sel) AccentGold.copy(alpha = 0.22f) else DarkSurfaceElevated)
                                    .clickable { selectedRating = r }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(r.label, fontSize = 11.sp, color = if (sel) AccentGold else TextSecondary)
                            }
                        }
                    }
                    Text("Work Status", color = TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FanficWorkStatus.entries.forEach { st ->
                            val sel = selectedWorkSt == st
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (sel) AccentJade.copy(alpha = 0.22f) else DarkSurfaceElevated)
                                    .clickable { selectedWorkSt = st }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(st.label, fontSize = 11.sp, color = if (sel) AccentJade else TextSecondary)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val cur = curInput.toDoubleOrNull() ?: item.currentProgress
                        val tot = totInput.toDoubleOrNull()?.takeIf { it > 0.0 }
                        val wc = wordsInput.toIntOrNull()?.takeIf { it > 0 }
                        onUpdateQuickMetadata(cur, tot, wc, authorInput, fandomInput, selectedRating.code, selectedWorkSt)
                        onDismissMetadataEditor()
                    }
                ) {
                    Text("Save", color = AccentGold, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissMetadataEditor) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }

    if (showJumpChapterDialog) {
        AlertDialog(
            onDismissRequest = onDismissJumpChapter,
            containerColor = DarkSurfaceCard,
            title = { Text("Jump to Chapter", color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Enter a chapter number to open it in your browser or mark chapters read up to it:",
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                    OutlinedTextField(
                        value = jumpChapterInput,
                        onValueChange = { onJumpChapterInputChange(it.filter { c -> c.isDigit() }) },
                        label = { Text("Chapter Number (1 - ${categoryChapters.maxOfOrNull { it.chapterNumber } ?: 1})") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(
                        onClick = {
                            val num = jumpChapterInput.toIntOrNull()
                            val target = categoryChapters.firstOrNull { it.chapterNumber == num }
                            if (target != null) {
                                onHighlightChapter(target.chapterNumber)
                                onMarkReadUpTo(target)
                            }
                            onDismissJumpChapter()
                        }
                    ) {
                        Text("Mark Read Up To", color = AccentJade, fontWeight = FontWeight.Bold)
                    }
                    TextButton(
                        onClick = {
                            val num = jumpChapterInput.toIntOrNull()
                            val target = categoryChapters.firstOrNull { it.chapterNumber == num }
                            if (target != null) {
                                onHighlightChapter(target.chapterNumber)
                                val u = target.chapterUrl?.takeIf { it.isNotBlank() } ?: item.fanficSourceUrl
                                if (!u.isNullOrBlank()) onOpenExternalUrl(u)
                            }
                            onDismissJumpChapter()
                        }
                    ) {
                        Text("Open Ch.", color = AccentGold, fontWeight = FontWeight.Bold)
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissJumpChapter) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }

    editingNoteChapter?.let { targetCh ->
        var noteInput by remember(targetCh.id) { mutableStateOf(targetCh.userNote.orEmpty()) }
        var ratingInput by remember(targetCh.id) { mutableStateOf(targetCh.userRating?.toString().orEmpty()) }
        AlertDialog(
            onDismissRequest = onDismissEditNote,
            containerColor = DarkSurfaceCard,
            title = {
                Text(
                    text = "Ch. ${targetCh.chapterNumber}: ${targetCh.title}",
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = noteInput,
                        onValueChange = { noteInput = it },
                        label = { Text("Personal Chapter Note / Favorite Quote") },
                        minLines = 2,
                        maxLines = 5,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = ratingInput,
                        onValueChange = { ratingInput = it },
                        label = { Text("Chapter Rating (0 - 10, optional)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val r = ratingInput.toFloatOrNull()?.coerceIn(0f, 10f)
                        onUpdateChapterNote(targetCh, noteInput, r)
                        onDismissEditNote()
                    }
                ) {
                    Text("Save Note", color = AccentGold, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissEditNote) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }

    if (showAddMirrorDialog) {
        AlertDialog(
            onDismissRequest = onDismissAddMirror,
            containerColor = DarkSurfaceCard,
            title = { Text("Link Mirror or Source URL", color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = mirrorUrlInput,
                    onValueChange = onMirrorUrlInputChange,
                    singleLine = true,
                    label = { Text("AO3 / FF.net / SB / SV / QQ URL") },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AccentGold,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    )
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (mirrorUrlInput.isNotBlank()) {
                            onLinkMirrorUrl(mirrorUrlInput.trim())
                            onMirrorUrlInputChange("")
                        }
                        onDismissAddMirror()
                    }
                ) {
                    Text("Link & Check", color = AccentGold, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissAddMirror) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }

    if (showAddChapterDialog) {
        AlertDialog(
            onDismissRequest = onDismissAddChapter,
            containerColor = DarkSurfaceCard,
            title = { Text("Add Chapter / Threadmark", color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = manualChapNumber,
                        onValueChange = { onManualChapNumberChange(it.filter { c -> c.isDigit() }) },
                        label = { Text("Chapter Number") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = manualChapTitle,
                        onValueChange = onManualChapTitleChange,
                        label = { Text("Chapter / Threadmark Title") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = manualChapUrl,
                        onValueChange = onManualChapUrlChange,
                        label = { Text("Optional Direct URL") },
                        singleLine = true
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FanficThreadmarkCategory.entries.forEach { cat ->
                            val sel = manualChapCategory == cat
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (sel) AccentGold.copy(alpha = 0.22f) else DarkSurfaceElevated)
                                    .clickable { onManualChapCategoryChange(cat) }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(cat.label, fontSize = 11.sp, color = if (sel) AccentGold else TextSecondary)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val num = manualChapNumber.toIntOrNull() ?: ((chapters.maxOfOrNull { it.chapterNumber } ?: 0) + 1)
                        val title = manualChapTitle.trim().ifBlank { "Chapter $num" }
                        onAddManualChapter(num, title, manualChapCategory.name, manualChapUrl.trim().ifBlank { null })
                        onManualChapTitleChange("")
                        onManualChapUrlChange("")
                        onDismissAddChapter()
                    }
                ) {
                    Text("Add", color = AccentGold, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissAddChapter) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }
}
