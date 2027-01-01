package com.omnitrack.app.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.feedback.BugReportArea
import com.omnitrack.app.data.feedback.BugReportClient
import com.omnitrack.app.data.feedback.BugReportDiagnostics
import com.omnitrack.app.data.feedback.BugReportDraft
import com.omnitrack.app.data.feedback.BugReportPayload
import com.omnitrack.app.data.feedback.BugReportResult
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.TextMuted
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun BugReportSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // confirmValueChange reads isSending at swipe time, so drag-to-dismiss
    // is blocked mid-upload too, not just tap-outside/back.
    var isSending by remember { mutableStateOf(false) }
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { !isSending }
    )

    var areaName by rememberSaveable { mutableStateOf(BugReportArea.OTHER.name) }
    var description by rememberSaveable { mutableStateOf("") }
    var includeDiagnostics by rememberSaveable { mutableStateOf(true) }
    var screenshotUri by rememberSaveable { mutableStateOf<String?>(null) }
    var screenshotBytes by remember { mutableStateOf<ByteArray?>(null) }
    var screenshotNonce by rememberSaveable { mutableStateOf(0) }
    var isPreparingScreenshot by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var showPreview by remember { mutableStateOf(false) }

    val area = BugReportArea.entries.firstOrNull { it.name == areaName } ?: BugReportArea.OTHER
    val busy = isSending || isPreparingScreenshot

    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult // cancelled: keep previous state
        screenshotBytes = null
        status = null
        screenshotUri = uri.toString()
        screenshotNonce++ // re-picking the same image must retrigger compression
    }

    // (Re)compress whenever a uri is present but bytes are not: fresh pick,
    // rotation (uri survives rememberSaveable, bytes do not), process death.
    LaunchedEffect(screenshotUri, screenshotNonce) {
        val uriString = screenshotUri ?: return@LaunchedEffect
        if (screenshotBytes != null) return@LaunchedEffect
        isPreparingScreenshot = true
        val prepared = try {
            withContext(Dispatchers.IO) { compressScreenshot(context, Uri.parse(uriString)) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        isPreparingScreenshot = false
        if (prepared == null) {
            status = false to "Could not read that screenshot. Please pick it again."
            screenshotUri = null
        } else {
            screenshotBytes = prepared
        }
    }

    ModalBottomSheet(
        modifier = Modifier.safeSheetInsets(),
        onDismissRequest = { if (!isSending) onDismiss() },
        sheetState = sheetState,
        containerColor = AmoledBlack,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Report a Bug",
                    color = TextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                IconButton(onClick = { if (!isSending) onDismiss() }, enabled = !isSending) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = TextMuted)
                }
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                BugReportArea.entries.forEach { option ->
                    val selected = option == area
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (selected) AccentGold else Color.White.copy(alpha = 0.05f))
                            .border(
                                width = 0.6.dp,
                                color = if (selected) AccentGold else Color.White.copy(alpha = 0.14f),
                                shape = RoundedCornerShape(6.dp)
                            )
                            .clickable(enabled = !busy) { areaName = option.name }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = option.label,
                            color = if (selected) AmoledBlack else TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            OutlinedTextField(
                value = description,
                onValueChange = {
                    if (it.length <= BugReportPayload.MAX_DESCRIPTION) {
                        description = it
                        status = null
                    }
                },
                label = { Text("What happened & what did you expect?") },
                enabled = !busy,
                minLines = 4,
                maxLines = 8,
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = AccentGold,
                    focusedLabelColor = AccentGold,
                    unfocusedTextColor = TextPrimary,
                    focusedTextColor = TextPrimary
                )
            )
            Text(
                text = "${description.trim().length} / ${BugReportPayload.MAX_DESCRIPTION}",
                color = TextSecondary,
                fontSize = 11.sp
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = {
                        picker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    enabled = !busy,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        when {
                            isPreparingScreenshot -> "Preparing screenshot…"
                            screenshotUri == null -> "Attach Screenshot"
                            else -> "Change Screenshot"
                        }
                    )
                }
                if (screenshotUri != null && !isPreparingScreenshot) {
                    TextButton(
                        onClick = {
                            screenshotUri = null
                            screenshotBytes = null
                        },
                        enabled = !busy,
                        shape = RoundedCornerShape(8.dp)
                    ) { Text("Remove") }
                }
            }
            if (screenshotBytes != null) {
                Text(
                    text = "Screenshot attached (${(screenshotBytes!!.size / 1024).coerceAtLeast(1)} KB)",
                    color = TextSecondary,
                    fontSize = 12.sp
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = "Include device info & scrubbed logs",
                        color = TextPrimary,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "File paths, book names, and API keys are stripped before upload.",
                        color = TextSecondary,
                        fontSize = 12.sp,
                        lineHeight = 16.sp
                    )
                }
                Switch(
                    checked = includeDiagnostics,
                    onCheckedChange = { includeDiagnostics = it },
                    enabled = !busy,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = AmoledBlack,
                        checkedTrackColor = AccentGold
                    )
                )
            }

            TextButton(onClick = { showPreview = true }, enabled = !busy, shape = RoundedCornerShape(8.dp)) {
                Text("Preview attached diagnostics", color = AccentGold)
            }

            status?.let { (ok, message) ->
                Text(
                    text = message,
                    color = if (ok) AccentGold else Color(0xFFFF8A80),
                    fontSize = 13.sp
                )
            }

            Button(
                onClick = {
                    if (busy) return@Button
                    val trimmed = description.trim()
                    if (trimmed.length < BugReportPayload.MIN_DESCRIPTION) {
                        status = false to
                            "Please describe the bug in at least ${BugReportPayload.MIN_DESCRIPTION} characters."
                        return@Button
                    }
                    isSending = true
                    status = null
                    scope.launch {
                        try {
                            // Log collection + scrubbing off the main thread.
                            val diagnostics = withContext(Dispatchers.IO) {
                                BugReportDiagnostics.collect(includeDiagnostics)
                            }
                            val draft = BugReportDraft(
                                area = area,
                                description = description,
                                screenshotJpeg = screenshotBytes,
                                diagnostics = diagnostics
                            )
                            val validationError = BugReportPayload.validate(draft)
                            if (validationError != null) {
                                status = false to validationError
                                return@launch
                            }
                            when (val result = BugReportClient.send(draft)) {
                                is BugReportResult.Success -> {
                                    status = true to if (result.issueNumber != null) {
                                        "Bug report sent (#${result.issueNumber}). Thank you!"
                                    } else {
                                        "Bug report sent. Thank you!"
                                    }
                                    description = ""
                                    screenshotUri = null
                                    screenshotBytes = null
                                }
                                is BugReportResult.Failure -> {
                                    status = false to result.message
                                }
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            status = false to "Could not prepare the report. Please try again."
                        } finally {
                            isSending = false
                        }
                    }
                },
                enabled = !busy,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AccentGold,
                    contentColor = AmoledBlack
                )
            ) {
                if (isSending) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = AmoledBlack,
                        strokeWidth = 2.dp
                    )
                    Spacer(Modifier.width(10.dp))
                    Text("Sending\u2026", fontWeight = FontWeight.Bold)
                } else {
                    Text("Send Bug Report", fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    if (showPreview) {
        var previewText by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(showPreview, includeDiagnostics) {
            previewText = null
            if (!includeDiagnostics) return@LaunchedEffect
            previewText = withContext(Dispatchers.IO) {
                BugReportDiagnostics.collect(includeDiagnostics).previewText()
            }
        }
        AlertDialog(
            onDismissRequest = { showPreview = false },
            containerColor = AmoledBlack,
            shape = RoundedCornerShape(10.dp),
            title = { Text("Diagnostics Preview", color = TextPrimary) },
            text = {
                Text(
                    text = when {
                        !includeDiagnostics -> "Diagnostics are off. Only the area, description" +
                            (if (screenshotBytes != null) " and screenshot" else "") + " will be sent."
                        previewText == null -> "Preparing preview\u2026"
                        else -> previewText!!
                    },
                    color = TextSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState())
                )
            },
            confirmButton = {
                TextButton(onClick = { showPreview = false }, shape = RoundedCornerShape(8.dp)) {
                    Text("Close", color = AccentGold)
                }
            }
        )
    }
}

/** Decode downsampled, cap longest side at 1280, JPEG until <=500 KB. Never loads full-size bitmap. */
private fun compressScreenshot(context: Context, uri: Uri): ByteArray? {
    val resolver = context.contentResolver
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

    var sample = 1
    while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 1280) sample *= 2
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    var bitmap = resolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, options)
    } ?: return null

    try {
        repeat(6) {
            val longest = max(bitmap.width, bitmap.height)
            if (longest > 1280) {
                val scale = 1280f / longest
                val scaled = Bitmap.createScaledBitmap(
                    bitmap,
                    (bitmap.width * scale).roundToInt().coerceAtLeast(1),
                    (bitmap.height * scale).roundToInt().coerceAtLeast(1),
                    true
                )
                if (scaled !== bitmap) bitmap.recycle()
                bitmap = scaled
            }
            for (quality in intArrayOf(82, 68, 52, 38)) {
                val out = ByteArrayOutputStream()
                bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
                val bytes = out.toByteArray()
                if (bytes.size <= BugReportPayload.MAX_SCREENSHOT_BYTES) return bytes
            }
            val smaller = Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * 0.75f).roundToInt().coerceAtLeast(1),
                (bitmap.height * 0.75f).roundToInt().coerceAtLeast(1),
                true
            )
            if (smaller !== bitmap) bitmap.recycle()
            bitmap = smaller
        }
        return null
    } finally {
        if (!bitmap.isRecycled) bitmap.recycle()
    }
}
