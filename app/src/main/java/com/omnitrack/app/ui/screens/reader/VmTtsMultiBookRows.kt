package com.omnitrack.app.ui.screens.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.omnitrack.app.data.db.entity.LocalEpubFileEntity
import com.omnitrack.app.data.reader.tts.TtsCacheSnapshotBuilder
import com.omnitrack.app.data.reader.tts.VmTtsBookSubmission
import com.omnitrack.app.data.reader.tts.VmTtsEngine

internal enum class MultiBookScopeOption(val label: String) {
    CURRENT_CH("Current ch."),
    NEXT_5("Next 5 ch."),
    NEXT_20("Next 20 ch."),
    WHOLE_BOOK("Whole book"),
    CUSTOM_TOC("Custom TOC")
}

internal data class QueueableBookItem(
    val epub: LocalEpubFileEntity,
    val title: String,
    val coverModel: String?
)

internal data class PreparedMultiBookBatch(
    val engine: VmTtsEngine,
    val books: List<VmTtsBookSubmission>,
    val totalChapters: Int,
    val totalUnits: Int,
    val cachedOnPhoneCount: Int,
    val alreadyOnVmCount: Int,
    val uncachedToGenerateCount: Int,
    val uncachedUtf8Bytes: Long,
    val estimatedCostUsd: Double,
    val vmFreeBytes: Long,
    val isPaidFish: Boolean
)

@Composable
internal fun MultiBookQueueItemRow(
    item: QueueableBookItem,
    chosenScope: MultiBookScopeOption?,
    customTocLabel: String?,
    isLoadingToc: Boolean,
    palette: TtsMenuPalette,
    onToggleSelect: (Boolean) -> Unit,
    onCycleScope: () -> Unit,
    onOpenTocPicker: () -> Unit
) {
    val epub = item.epub
    val isChecked = chosenScope != null
    val unselectedSubtitle = buildString {
        epub.chapterCount?.takeIf { it > 0 }?.let { append("$it ch.") }
        epub.author?.takeIf { it.isNotBlank() }?.let {
            if (isNotEmpty()) append(" · ")
            append(it)
        }
        if (isEmpty()) append("Tap to select")
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (isChecked) palette.selectedFill else Color.Transparent)
            .clickable { onToggleSelect(!isChecked) }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(
            checked = isChecked,
            onCheckedChange = onToggleSelect,
            colors = CheckboxDefaults.colors(
                checkedColor = palette.accent,
                checkmarkColor = palette.onAccent,
                uncheckedColor = palette.textMuted
            )
        )
        Spacer(Modifier.width(4.dp))
        Box(
            modifier = Modifier
                .size(width = 40.dp, height = 56.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(palette.subtleFill),
            contentAlignment = Alignment.Center
        ) {
            if (!item.coverModel.isNullOrBlank()) {
                AsyncImage(
                    model = item.coverModel,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = Icons.Filled.MenuBook,
                    contentDescription = null,
                    tint = palette.textMuted,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.title,
                color = palette.textPrimary,
                fontSize = 14.sp,
                fontWeight = if (isChecked) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            val scopeDesc = when (chosenScope) {
                MultiBookScopeOption.CUSTOM_TOC -> customTocLabel ?: "Custom chapters"
                null -> unselectedSubtitle
                else -> chosenScope.label
            }
            Text(
                text = scopeDesc,
                color = if (isChecked) palette.accent else palette.textMuted,
                fontSize = 11.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (isChecked) {
            Column(horizontalAlignment = Alignment.End) {
                TextButton(onClick = onCycleScope) {
                    Text(
                        text = if (chosenScope == MultiBookScopeOption.CUSTOM_TOC) "Preset" else chosenScope!!.label,
                        color = palette.accent,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false
                    )
                }
                TextButton(enabled = !isLoadingToc, onClick = onOpenTocPicker) {
                    Text("Pick TOC", color = palette.textSecondary, fontSize = 11.sp, maxLines = 1, softWrap = false)
                }
            }
        }
    }
    HorizontalDivider(color = palette.divider)
}

@Composable
internal fun MultiBookBatchEstimateBlock(
    prepared: PreparedMultiBookBatch,
    palette: TtsMenuPalette
) {
    Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("BATCH ESTIMATE", color = palette.accent, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        Text(
            text = "${prepared.books.size} book(s) · ${prepared.totalChapters} ch. · ${prepared.totalUnits} total units",
            color = palette.textPrimary,
            fontSize = 13.sp
        )
        Text(
            text = "Phone cached: ${prepared.cachedOnPhoneCount} · Already on VM: ${prepared.alreadyOnVmCount} · To generate: ${prepared.uncachedToGenerateCount}",
            color = palette.textSecondary,
            fontSize = 12.sp
        )
        val costLine = when {
            prepared.engine == VmTtsEngine.MODAL_FISH && prepared.uncachedToGenerateCount > 0 ->
                "Will wake Modal GPU for ${prepared.uncachedToGenerateCount} window(s)"
            prepared.engine == VmTtsEngine.MODAL_FISH -> "All windows already cached — no GPU wake"
            prepared.isPaidFish -> String.format(java.util.Locale.US, "PAID MODEL: ~\$%.2f est. (${TtsCacheSnapshotBuilder.formatBytes(prepared.uncachedUtf8Bytes)} text)", prepared.estimatedCostUsd)
            else -> "Free tier (\$0.00)"
        }
        Text(
            text = costLine,
            color = if (prepared.isPaidFish) palette.danger else palette.success,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = "VM free quota: ${TtsCacheSnapshotBuilder.formatBytes(prepared.vmFreeBytes)}",
            color = palette.textMuted,
            fontSize = 11.5.sp
        )
    }
}

@Composable
internal fun MultiBookPaidConfirmDialog(
    prepared: PreparedMultiBookBatch?,
    palette: TtsMenuPalette,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        titleContentColor = palette.textPrimary,
        textContentColor = palette.textSecondary,
        title = { Text("Confirm Paid Multi-Chapter Queue?") },
        text = {
            Text(
                text = String.format(
                    java.util.Locale.US,
                    "You selected a paid Fish API model across %d chapters (%d uncached units). Estimated cost: ~\$%.2f. Switch to S3 Pro Free for \$0.00, or confirm to spend from your Fish Audio balance.",
                    prepared?.totalChapters ?: 0,
                    prepared?.uncachedToGenerateCount ?: 0,
                    prepared?.estimatedCostUsd ?: 0.0
                ),
                fontSize = 13.sp,
                lineHeight = 18.sp
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("Confirm Paid Spend", color = palette.danger, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = palette.textSecondary) }
        }
    )
}
