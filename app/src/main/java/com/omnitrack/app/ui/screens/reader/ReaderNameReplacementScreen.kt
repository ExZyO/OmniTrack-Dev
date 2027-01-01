package com.omnitrack.app.ui.screens.reader

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.OmniTrackApplication
import com.omnitrack.app.data.db.entity.ReaderReplaceRuleEntity
import com.omnitrack.app.data.reader.ReaderTextReplacer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class EditableRuleRow(
    val localId: Int,
    var original: String,
    var replacement: String
)

/**
 * Full-screen Per-Book & Global Name Replacement editor with Details cinematic blurred backdrop,
 * crisp white controls, live search filter, Case Sensitive / Regex toggles, and Import/Export/Clear.
 */
@Composable
fun ReaderNameReplacementScreen(
    bookTitle: String? = null,
    bookRuleKey: String? = null,
    coverModel: String? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as OmniTrackApplication }
    val repository = app.repository
    val scope = rememberCoroutineScope()

    val hasBookScope = !bookRuleKey.isNullOrBlank()
    var activeTab by remember { mutableIntStateOf(if (hasBookScope) 0 else 1) }
    val activeScopeKey = if (activeTab == 0 && hasBookScope) bookRuleKey!! else ReaderTextReplacer.GLOBAL_SCOPE

    var showSearchBar by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var caseSensitive by remember { mutableStateOf(false) }
    var useRegex by remember { mutableStateOf(false) }

    val draftRows = remember { mutableStateListOf<EditableRuleRow>() }
    var nextLocalId by remember { mutableIntStateOf(1) }

    // Load saved rules whenever active scope changes
    LaunchedEffect(activeScopeKey) {
        val loaded = repository.getReaderReplaceRulesForScopeOnce(activeScopeKey, isTtsFilter = false)
        draftRows.clear()
        loaded.forEach { r ->
            draftRows.add(EditableRuleRow(nextLocalId++, r.originalText, r.replacementText))
        }
        caseSensitive = loaded.any { it.caseSensitive }
        useRegex = loaded.any { it.isRegex }
    }

    val importTxtLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val rawText = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                }.getOrNull()
            }
            if (!rawText.isNullOrBlank()) {
                val parsed = ReaderTextReplacer.parseHashArrowFormat(rawText, activeScopeKey)
                parsed.forEach { r ->
                    draftRows.add(EditableRuleRow(nextLocalId++, r.originalText, r.replacementText))
                }
                Toast.makeText(context, "Imported ${parsed.size} rules", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val exportTxtLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val snapshot = draftRows
            .filter { it.original.isNotEmpty() }
            .map {
                ReaderReplaceRuleEntity(
                    scopeKey = activeScopeKey,
                    originalText = it.original,
                    replacementText = it.replacement
                )
            }
        val exported = ReaderTextReplacer.exportHashArrowFormat(snapshot)
        scope.launch {
            val wroteOk = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use { writer ->
                        writer.write(exported)
                    } != null
                }.getOrDefault(false)
            }
            Toast.makeText(
                context,
                if (wroteOk) "Exported ${snapshot.size} rules to file" else "Could not save replacement rules file",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    fun saveCurrentScope(closeAfter: Boolean) {
        val entities = draftRows
            .filter { it.original.isNotEmpty() }
            .mapIndexed { idx, row ->
                ReaderReplaceRuleEntity(
                    scopeKey = activeScopeKey,
                    originalText = row.original,
                    replacementText = row.replacement,
                    isRegex = useRegex,
                    caseSensitive = caseSensitive,
                    isTtsFilter = false,
                    isEnabled = true,
                    sortOrder = idx
                )
            }
        scope.launch {
            repository.saveReaderReplaceRulesForScope(activeScopeKey, isTtsFilter = false, rules = entities)
            Toast.makeText(context, "Saved ${entities.size} replacement rules", Toast.LENGTH_SHORT).show()
            if (closeAfter) onDismiss()
        }
    }

    ReaderCinematicBackdrop(coverModel = coverModel) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding().displayCutoutPadding()
                .navigationBarsPadding()
        ) {
            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                }
                Text(
                    text = "Name Replacement",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = {
                    showSearchBar = !showSearchBar
                    if (!showSearchBar) searchQuery = ""
                }) {
                    Icon(
                        imageVector = if (showSearchBar) Icons.Filled.Close else Icons.Filled.Search,
                        contentDescription = "Filter rules",
                        tint = Color.White
                    )
                }
            }

            // 2-tab underline strip when opened from a book
            if (hasBookScope) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                ) {
                    listOf("This Book", "Global (All Books)").forEachIndexed { idx, label ->
                        val selected = activeTab == idx
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .weight(1f)
                                .clickable { activeTab = idx }
                                .padding(vertical = 10.dp)
                        ) {
                            Text(
                                text = label,
                                color = if (selected) Color.White else Color.White.copy(alpha = 0.62f),
                                fontSize = 14.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                            )
                            Spacer(Modifier.height(6.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(0.65f)
                                    .height(2.dp)
                                    .background(if (selected) Color.White else Color.Transparent)
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.14f))

            if (showSearchBar) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .height(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.White.copy(alpha = 0.10f))
                        .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        singleLine = true,
                        textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                        cursorBrush = SolidColor(Color.White),
                        decorationBox = { inner ->
                            if (searchQuery.isEmpty()) {
                                Text("Filter replacement rules…", color = Color.White.copy(alpha = 0.55f), fontSize = 14.sp)
                            }
                            inner()
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            // Subtitle
            Text(
                text = if (activeTab == 0 && !bookTitle.isNullOrBlank()) {
                    "$bookTitle · Applied live without editing the file"
                } else {
                    "Global Rules · Applied across every book in OmniTrack"
                },
                color = Color.White.copy(alpha = 0.80f),
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
            )

            // Editable Rule Rows
            val q = searchQuery.trim().lowercase()
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)
            ) {
                itemsIndexed(draftRows, key = { _, item -> item.localId }) { idx, row ->
                    if (q.isNotEmpty() &&
                        !row.original.lowercase().contains(q) &&
                        !row.replacement.lowercase().contains(q)
                    ) {
                        return@itemsIndexed
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        RuleInlineInput(
                            value = row.original,
                            placeholder = "Original text",
                            onValueChange = { next ->
                                draftRows[idx] = row.copy(original = next)
                            },
                            modifier = Modifier.weight(1f)
                        )
                        Text("→", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        RuleInlineInput(
                            value = row.replacement,
                            placeholder = "(remove)",
                            onValueChange = { next ->
                                draftRows[idx] = row.copy(replacement = next)
                            },
                            modifier = Modifier.weight(1f)
                        )
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color.White.copy(alpha = 0.12f))
                                .clickable { draftRows.removeAt(idx) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Remove,
                                contentDescription = "Remove rule",
                                tint = Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    HorizontalDivider(color = Color.White.copy(alpha = 0.09f))
                }

                item {
                    Spacer(Modifier.height(12.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(42.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.White.copy(alpha = 0.09f))
                            .border(1.dp, Color.White.copy(alpha = 0.20f), RoundedCornerShape(10.dp))
                            .clickable {
                                draftRows.add(EditableRuleRow(nextLocalId++, "", ""))
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "+ Add Rule",
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                }
            }

            // Bottom options & actions panel
            HorizontalDivider(color = Color.White.copy(alpha = 0.14f))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.92f))
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { caseSensitive = !caseSensitive },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Case Sensitive", color = Color.White, fontSize = 14.sp)
                    Switch(
                        checked = caseSensitive,
                        onCheckedChange = { caseSensitive = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.Black,
                            checkedTrackColor = Color.White,
                            uncheckedThumbColor = Color.White,
                            uncheckedTrackColor = Color.White.copy(alpha = 0.22f)
                        )
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { useRegex = !useRegex },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Use Regular Expression", color = Color.White, fontSize = 14.sp)
                    Switch(
                        checked = useRegex,
                        onCheckedChange = { useRegex = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.Black,
                            checkedTrackColor = Color.White,
                            uncheckedThumbColor = Color.White,
                            uncheckedTrackColor = Color.White.copy(alpha = 0.22f)
                        )
                    )
                }

                Spacer(Modifier.height(2.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Text(
                            text = "Import",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clickable { importTxtLauncher.launch(arrayOf("*/*")) }
                                .padding(vertical = 6.dp)
                        )
                        Text(
                            text = "Export",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clickable {
                                    val validCount = draftRows.count { it.original.isNotEmpty() }
                                    if (validCount == 0) {
                                        Toast.makeText(context, "No rules to export", Toast.LENGTH_SHORT).show()
                                    } else {
                                        val suggestedName = if (activeTab == 0 && hasBookScope) {
                                            "omnitrack_replace_rules_book.txt"
                                        } else {
                                            "omnitrack_replace_rules_global.txt"
                                        }
                                        exportTxtLauncher.launch(suggestedName)
                                    }
                                }
                                .padding(vertical = 6.dp)
                        )
                        Text(
                            text = "Clear",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clickable { draftRows.clear() }
                                .padding(vertical = 6.dp)
                        )
                    }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.White)
                            .clickable { saveCurrentScope(closeAfter = true) }
                            .padding(horizontal = 20.dp, vertical = 9.dp)
                    ) {
                        Text("Apply", color = Color.Black, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun RuleInlineInput(
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
            cursorBrush = SolidColor(Color.White),
            decorationBox = { inner ->
                if (value.isEmpty()) {
                    Text(placeholder, color = Color.White.copy(alpha = 0.45f), fontSize = 13.5.sp)
                }
                inner()
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp, horizontal = 2.dp)
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(Color.White.copy(alpha = 0.28f))
        )
    }
}
