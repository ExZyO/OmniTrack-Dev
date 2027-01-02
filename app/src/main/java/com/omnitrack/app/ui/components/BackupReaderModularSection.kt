package com.omnitrack.app.ui.components

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.OmniTrackApplication
import com.omnitrack.app.data.reader.ReaderAnnotationExportKind
import com.omnitrack.app.data.reader.ReaderAnnotationsBackupCodec
import com.omnitrack.app.data.reader.ReaderTextReplacer
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.TextMuted
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class GlobalReaderTransferSlot {
    HIGHLIGHTS,
    BOOKMARKS,
    NOTES,
    GLOBAL_REPLACE_RULES
}

/**
 * Pure AMOLED borderless section inside Backup & Restore -> Repair for exporting and importing
 * Highlights, Bookmarks, Notes, and Global Name Replacements independently across all books.
 */
@Composable
internal fun BackupReaderModularSection(
    context: Context,
    app: OmniTrackApplication,
    scope: CoroutineScope,
    isBusy: Boolean,
    onSetLocalStatus: (String?) -> Unit,
    onSetLocalError: (String?) -> Unit,
    onRefreshReaderCounts: suspend () -> Unit
) {
    var pendingExportText by remember { mutableStateOf<String?>(null) }
    var pendingExportLabel by remember { mutableStateOf("") }
    var pendingImportSlot by remember { mutableStateOf<GlobalReaderTransferSlot?>(null) }
    var isWorking by remember { mutableStateOf(false) }

    val exportJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val content = pendingExportText
        val label = pendingExportLabel
        pendingExportText = null
        if (uri != null && content != null) {
            scope.launch(Dispatchers.IO) {
                val ok = runCatching {
                    context.contentResolver.openOutputStream(uri)?.use {
                        it.write(content.toByteArray(Charsets.UTF_8))
                    }
                }.isSuccess
                withContext(Dispatchers.Main) {
                    val msg = if (ok) "Exported $label" else "Could not export $label"
                    if (ok) {
                        onSetLocalError(null)
                        onSetLocalStatus(msg)
                    } else {
                        onSetLocalError(msg)
                    }
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val exportTxtLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        val content = pendingExportText
        val label = pendingExportLabel
        pendingExportText = null
        if (uri != null && content != null) {
            scope.launch(Dispatchers.IO) {
                val ok = runCatching {
                    context.contentResolver.openOutputStream(uri)?.use {
                        it.write(content.toByteArray(Charsets.UTF_8))
                    }
                }.isSuccess
                withContext(Dispatchers.Main) {
                    val msg = if (ok) "Exported $label" else "Could not export $label"
                    if (ok) {
                        onSetLocalError(null)
                        onSetLocalStatus(msg)
                    } else {
                        onSetLocalError(msg)
                    }
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        val slot = pendingImportSlot
        pendingImportSlot = null
        if (uri == null || slot == null) return@rememberLauncherForActivityResult
        isWorking = true
        onSetLocalError(null)
        scope.launch(Dispatchers.IO) {
            val raw = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            }.getOrNull()
            if (raw == null) {
                withContext(Dispatchers.Main) {
                    isWorking = false
                    onSetLocalError("Could not read selected file")
                }
                return@launch
            }
            val result: Result<String> = when (slot) {
                GlobalReaderTransferSlot.HIGHLIGHTS -> {
                    ReaderAnnotationsBackupCodec.decodeForKind(raw, ReaderAnnotationExportKind.HIGHLIGHTS)
                        .map { decoded ->
                            val existing = app.repository.getAllReaderHighlightsOnce()
                            val batch = ReaderAnnotationsBackupCodec.filterNewHighlights(decoded.highlights, existing)
                            batch.toInsert.forEach { app.repository.upsertReaderHighlight(it.copy(id = 0L)) }
                            formatImportSummary("highlights", batch.toInsert.size, batch.skippedDuplicates)
                        }
                }
                GlobalReaderTransferSlot.BOOKMARKS -> {
                    ReaderAnnotationsBackupCodec.decodeForKind(raw, ReaderAnnotationExportKind.BOOKMARKS)
                        .map { decoded ->
                            val existing = app.repository.getAllReaderBookmarksOnce()
                            val batch = ReaderAnnotationsBackupCodec.filterNewBookmarks(decoded.bookmarks, existing)
                            batch.toInsert.forEach { app.repository.insertReaderBookmark(it.copy(id = 0L)) }
                            formatImportSummary("bookmarks", batch.toInsert.size, batch.skippedDuplicates)
                        }
                }
                GlobalReaderTransferSlot.NOTES -> {
                    ReaderAnnotationsBackupCodec.decodeForKind(
                        rawJson = raw,
                        expectedKind = ReaderAnnotationExportKind.NOTES,
                        keepImagePath = { path -> File(path).exists() }
                    ).map { decoded ->
                        val existing = app.repository.getAllReaderHighlightsOnce()
                        val batch = ReaderAnnotationsBackupCodec.filterNewHighlights(decoded.highlights, existing)
                        batch.toInsert.forEach { app.repository.upsertReaderHighlight(it.copy(id = 0L)) }
                        formatImportSummary("notes", batch.toInsert.size, batch.skippedDuplicates)
                    }
                }
                GlobalReaderTransferSlot.GLOBAL_REPLACE_RULES -> {
                    val parsed = ReaderTextReplacer.parseHashArrowFormat(
                        rawText = raw,
                        scopeKey = ReaderTextReplacer.GLOBAL_SCOPE,
                        isTtsFilter = false
                    )
                    if (parsed.isEmpty()) {
                        Result.failure(IllegalArgumentException("No valid name replacement rules found in file."))
                    } else {
                        val existing = app.repository.getReaderReplaceRulesForScopeOnce(ReaderTextReplacer.GLOBAL_SCOPE, false)
                        val existingKeys = existing.mapTo(HashSet()) { "${it.originalText}\u0000${it.replacementText}" }
                        val newRules = parsed.filter { existingKeys.add("${it.originalText}\u0000${it.replacementText}") }
                        if (newRules.isNotEmpty()) {
                            app.repository.upsertReaderReplaceRules(newRules)
                        }
                        val skipped = parsed.size - newRules.size
                        Result.success(formatImportSummary("global name rules", newRules.size, skipped))
                    }
                }
            }
            withContext(Dispatchers.Main) {
                isWorking = false
                onRefreshReaderCounts()
                result.fold(
                    onSuccess = { msg ->
                        onSetLocalError(null)
                        onSetLocalStatus(msg)
                        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                    },
                    onFailure = { err ->
                        val msg = err.message ?: "Import failed"
                        onSetLocalStatus(null)
                        onSetLocalError(msg)
                        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                    }
                )
            }
        }
    }

    fun startExport(slot: GlobalReaderTransferSlot) {
        if (isBusy || isWorking) return
        isWorking = true
        onSetLocalError(null)
        scope.launch(Dispatchers.IO) {
            val prepared: Pair<String, Pair<String, String>>? = when (slot) {
                GlobalReaderTransferSlot.HIGHLIGHTS -> {
                    val items = app.repository.getAllReaderHighlightsOnce()
                        .filterNot(ReaderAnnotationsBackupCodec::isNoteEntity)
                    if (items.isEmpty()) null else {
                        "Highlights" to ("omnitrack_highlights_all.json" to ReaderAnnotationsBackupCodec.encodeHighlights(items))
                    }
                }
                GlobalReaderTransferSlot.BOOKMARKS -> {
                    val items = app.repository.getAllReaderBookmarksOnce()
                    if (items.isEmpty()) null else {
                        "Bookmarks" to ("omnitrack_bookmarks_all.json" to ReaderAnnotationsBackupCodec.encodeBookmarks(items))
                    }
                }
                GlobalReaderTransferSlot.NOTES -> {
                    val items = app.repository.getAllReaderHighlightsOnce()
                        .filter(ReaderAnnotationsBackupCodec::isNoteEntity)
                    if (items.isEmpty()) null else {
                        "Notes" to ("omnitrack_notes_all.json" to ReaderAnnotationsBackupCodec.encodeNotes(items))
                    }
                }
                GlobalReaderTransferSlot.GLOBAL_REPLACE_RULES -> {
                    val items = app.repository.getReaderReplaceRulesForScopeOnce(ReaderTextReplacer.GLOBAL_SCOPE, false)
                    val formatted = ReaderTextReplacer.exportHashArrowFormat(items)
                    if (formatted.isBlank()) null else {
                        "Global Name Replacements" to ("omnitrack_replace_rules_global.txt" to formatted)
                    }
                }
            }
            withContext(Dispatchers.Main) {
                isWorking = false
                if (prepared == null) {
                    val emptyLabel = when (slot) {
                        GlobalReaderTransferSlot.HIGHLIGHTS -> "No highlights saved yet"
                        GlobalReaderTransferSlot.BOOKMARKS -> "No bookmarks saved yet"
                        GlobalReaderTransferSlot.NOTES -> "No notes saved yet"
                        GlobalReaderTransferSlot.GLOBAL_REPLACE_RULES -> "No global name replacement rules saved yet"
                    }
                    onSetLocalStatus(emptyLabel)
                    Toast.makeText(context, emptyLabel, Toast.LENGTH_SHORT).show()
                } else {
                    pendingExportLabel = prepared.first
                    pendingExportText = prepared.second.second
                    if (slot == GlobalReaderTransferSlot.GLOBAL_REPLACE_RULES) {
                        exportTxtLauncher.launch(prepared.second.first)
                    } else {
                        exportJsonLauncher.launch(prepared.second.first)
                    }
                }
            }
        }
    }

    val controlsEnabled = !isBusy && !isWorking

    Spacer(modifier = Modifier.height(6.dp))
    HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)
    Text(
        text = "READER DATA EXPORT & IMPORT",
        fontSize = 11.sp,
        fontWeight = FontWeight.Black,
        color = AccentGold,
        letterSpacing = 1.1.sp
    )
    Text(
        text = "Export or import highlights, bookmarks, notes, and global name replacements separately. Imports merge cleanly and skip duplicates.",
        fontSize = 11.5.sp,
        color = TextSecondary,
        lineHeight = 16.sp
    )

    Column(modifier = Modifier.fillMaxWidth()) {
        ModularReaderTransferRow(
            title = "Highlights",
            subtitle = "All books (.json)",
            enabled = controlsEnabled,
            onExport = { startExport(GlobalReaderTransferSlot.HIGHLIGHTS) },
            onImport = {
                pendingImportSlot = GlobalReaderTransferSlot.HIGHLIGHTS
                importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
            }
        )
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)
        ModularReaderTransferRow(
            title = "Bookmarks",
            subtitle = "All books (.json)",
            enabled = controlsEnabled,
            onExport = { startExport(GlobalReaderTransferSlot.BOOKMARKS) },
            onImport = {
                pendingImportSlot = GlobalReaderTransferSlot.BOOKMARKS
                importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
            }
        )
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)
        ModularReaderTransferRow(
            title = "Notes",
            subtitle = "All books (.json)",
            enabled = controlsEnabled,
            onExport = { startExport(GlobalReaderTransferSlot.NOTES) },
            onImport = {
                pendingImportSlot = GlobalReaderTransferSlot.NOTES
                importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
            }
        )
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)
        ModularReaderTransferRow(
            title = "Global Name Replacements",
            subtitle = "Shared rules across all books (.txt)",
            enabled = controlsEnabled,
            onExport = { startExport(GlobalReaderTransferSlot.GLOBAL_REPLACE_RULES) },
            onImport = {
                pendingImportSlot = GlobalReaderTransferSlot.GLOBAL_REPLACE_RULES
                importLauncher.launch(arrayOf("text/plain", "*/*"))
            }
        )
    }
}

@Composable
private fun ModularReaderTransferRow(
    title: String,
    subtitle: String,
    enabled: Boolean,
    onExport: () -> Unit,
    onImport: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = TextPrimary,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = subtitle,
                color = TextMuted,
                fontSize = 11.sp
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Export",
                color = if (enabled) AccentGold else TextMuted,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clickable(enabled = enabled, onClick = onExport)
                    .padding(horizontal = 4.dp, vertical = 6.dp)
            )
            Text(
                text = "Import",
                color = if (enabled) TextPrimary else TextMuted,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clickable(enabled = enabled, onClick = onImport)
                    .padding(horizontal = 4.dp, vertical = 6.dp)
            )
        }
    }
}

private fun formatImportSummary(label: String, imported: Int, skipped: Int): String = when {
    imported == 0 && skipped == 0 -> "No $label found in file"
    skipped > 0 -> "Imported $imported $label ($skipped duplicates skipped)"
    else -> "Imported $imported $label"
}
