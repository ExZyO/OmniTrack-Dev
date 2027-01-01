package com.omnitrack.app.ui.screens.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.reader.ReaderAnnotationLocator
import com.omnitrack.app.data.reader.ScannedBookFile
import com.omnitrack.app.data.reader.ScannedBookFolder
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.OnAccentColor
import com.omnitrack.app.ui.theme.TextMuted
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal enum class LocalBookSortMode(val label: String) {
    FILENAME("Filename"),
    TIME("Time"),
    LOCATION("Location")
}

internal sealed interface PickerListRow {
    val stableKey: String

    data class FolderHeader(
        val folder: ScannedBookFolder,
        val metaSummary: String,
        override val stableKey: String
    ) : PickerListRow

    data class SubGroupHeader(
        val folderTitle: String,
        val subGroup: String,
        override val stableKey: String
    ) : PickerListRow

    data class FileRow(
        val file: ScannedBookFile,
        val sizeLabel: String,
        val alreadyImported: Boolean,
        override val stableKey: String
    ) : PickerListRow

    data class FolderDivider(
        val folderTitle: String,
        override val stableKey: String
    ) : PickerListRow
}

internal fun filterAndSortBookFolders(
    scannedFolders: List<ScannedBookFolder>,
    searchQuery: String,
    sortMode: LocalBookSortMode,
    selectedFormats: Set<String>,
    minBytes: Long,
    ignoreDuplicates: Boolean,
    onlyInBackup: Boolean,
    importedBackupBookKeys: Set<String>,
    backupStemSet: Set<String>
): List<ScannedBookFolder> {
    val q = searchQuery.trim().lowercase()
    val seenDupKeys = HashSet<String>()
    val filtered = scannedFolders.mapNotNull { folder ->
        val matchingFiles = folder.files.filter { file ->
            val fmtOk = selectedFormats.isEmpty() || file.extension in selectedFormats
            val sizeOk = file.sizeBytes >= minBytes
            val qOk = q.isBlank() ||
                folder.title.lowercase().contains(q) ||
                file.fileName.lowercase().contains(q) ||
                (file.subfolderGroup?.lowercase()?.contains(q) == true)
            val dupOk = !ignoreDuplicates || seenDupKeys.add(file.duplicateKey)
            val backupOk = !onlyInBackup || importedBackupBookKeys.isEmpty() ||
                ReaderAnnotationLocator.matchesBackupSets(file.fileName, importedBackupBookKeys, backupStemSet)
            fmtOk && sizeOk && qOk && dupOk && backupOk
        }
        if (matchingFiles.isEmpty()) null
        else {
            val sortedMatching = when (sortMode) {
                LocalBookSortMode.FILENAME -> matchingFiles.sortedWith(
                    compareBy<ScannedBookFile>(
                        { it.subfolderGroup.orEmpty().lowercase() },
                        { it.fileName.lowercase() }
                    )
                )
                LocalBookSortMode.TIME -> matchingFiles.sortedByDescending { it.lastModifiedMs }
                LocalBookSortMode.LOCATION -> matchingFiles.sortedBy { it.relativePath.lowercase() }
            }
            folder.copy(
                latestModifiedMs = maxOf(
                    folder.latestModifiedMs,
                    sortedMatching.maxOfOrNull { it.lastModifiedMs } ?: 0L
                ),
                files = sortedMatching
            )
        }
    }
    return when (sortMode) {
        LocalBookSortMode.FILENAME -> filtered.sortedWith(compareBy { it.title.lowercase() })
        LocalBookSortMode.TIME -> filtered.sortedWith(
            compareByDescending<ScannedBookFolder> { it.latestModifiedMs }
                .thenBy { it.title.lowercase() }
        )
        LocalBookSortMode.LOCATION -> filtered.sortedWith(
            compareBy<ScannedBookFolder> { it.relativePath.lowercase() }
                .thenBy { it.title.lowercase() }
        )
    }
}

internal fun flattenPickerRows(
    filteredFolders: List<ScannedBookFolder>,
    sortMode: LocalBookSortMode,
    isFileAlreadyImported: (ScannedBookFile) -> Boolean
): List<PickerListRow> {
    val dateFmt = SimpleDateFormat("MMM d", Locale.US)
    val rows = ArrayList<PickerListRow>(filteredFolders.size * 4)
    val seenKeys = HashMap<String, Int>(filteredFolders.size * 4)
    fun uniqueKey(base: String): String {
        val count = (seenKeys[base] ?: 0) + 1
        seenKeys[base] = count
        return if (count == 1) base else "$base#$count"
    }
    filteredFolders.forEach { folder ->
        val folderKey = folder.relativePath.ifBlank { folder.title }
        val dateLabel = if (folder.latestModifiedMs > 0L) dateFmt.format(Date(folder.latestModifiedMs)) else ""
        val subGroupCount = folder.files.mapNotNull { it.subfolderGroup }.distinct().size
        val importedInFolder = folder.files.count { isFileAlreadyImported(it) }
        val metaParts = buildList {
            add("${folder.files.size} file${if (folder.files.size == 1) "" else "s"}")
            if (importedInFolder > 0) add("$importedInFolder in Library")
            if (subGroupCount > 0) add("$subGroupCount subfolder group${if (subGroupCount == 1) "" else "s"}")
            if (dateLabel.isNotBlank()) add(dateLabel)
        }
        rows.add(PickerListRow.FolderHeader(folder, metaParts.joinToString(" · "), uniqueKey("hdr:$folderKey")))
        var lastSubGroup: String? = null
        folder.files.forEach { file ->
            val sg = file.subfolderGroup
            if (sortMode != LocalBookSortMode.TIME && !sg.isNullOrBlank() && sg != lastSubGroup) {
                rows.add(PickerListRow.SubGroupHeader(folder.title, sg, uniqueKey("grp:$folderKey|$sg")))
            }
            lastSubGroup = sg
            val fSize = formatPickerFileSize(file.sizeBytes)
            val fMeta = if (sortMode == LocalBookSortMode.TIME && file.lastModifiedMs > 0L) {
                "$fSize · ${dateFmt.format(Date(file.lastModifiedMs))}"
            } else {
                fSize
            }
            rows.add(
                PickerListRow.FileRow(
                    file = file,
                    sizeLabel = fMeta,
                    alreadyImported = isFileAlreadyImported(file),
                    stableKey = uniqueKey("file:${file.uri}")
                )
            )
        }
        rows.add(PickerListRow.FolderDivider(folder.title, uniqueKey("div:$folderKey")))
    }
    return rows
}

internal fun formatPickerFileSize(bytes: Long): String {
    if (bytes <= 0L) return "0 KB"
    val kb = bytes / 1024.0
    return if (kb >= 1024.0) String.format(Locale.US, "%.1f MB", kb / 1024.0)
    else String.format(Locale.US, "%.0f KB", kb.coerceAtLeast(1.0))
}

@Composable
internal fun LocalBookPickerHeaderAndSearch(
    isImporting: Boolean,
    searchQuery: String,
    showSortFilterDrawer: Boolean,
    activeFolderName: String?,
    onBack: () -> Unit,
    onPickFolder: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSelectAll: () -> Unit,
    onSelectNone: () -> Unit,
    onToggleSortFilterDrawer: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding().displayCutoutPadding()
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack, enabled = !isImporting) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Back",
                tint = if (isImporting) TextMuted else TextPrimary
            )
        }
        Text(text = "Add Local Books", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        IconButton(onClick = onPickFolder) {
            Icon(imageVector = Icons.Outlined.CreateNewFolder, contentDescription = "Choose Books Folder", tint = TextPrimary)
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(Color.White.copy(alpha = 0.06f))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(imageVector = Icons.Default.Search, contentDescription = null, tint = AccentGold, modifier = Modifier.size(16.dp))
        BasicTextField(
            value = searchQuery,
            onValueChange = onSearchQueryChange,
            singleLine = true,
            textStyle = TextStyle(color = TextPrimary, fontSize = 13.5.sp),
            cursorBrush = SolidColor(AccentGold),
            modifier = Modifier.weight(1f),
            decorationBox = { inner ->
                if (searchQuery.isEmpty()) Text("Search folders or ebooks...", color = TextMuted, fontSize = 13.5.sp)
                inner()
            }
        )
        if (searchQuery.isNotEmpty()) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = "Clear",
                tint = TextMuted,
                modifier = Modifier.size(16.dp).clickable { onSearchQueryChange("") }
            )
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Select All",
                color = AccentGold,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clickable(onClick = onSelectAll)
                    .padding(vertical = 4.dp)
            )
            Text(
                text = "Select None",
                color = TextSecondary,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clickable(onClick = onSelectNone)
                    .padding(vertical = 4.dp)
            )
        }
        PickerMiniPill(
            label = "Sort & Filter",
            selected = showSortFilterDrawer,
            leadingIcon = {
                Icon(
                    imageVector = Icons.Outlined.FilterList,
                    contentDescription = null,
                    tint = if (showSortFilterDrawer) OnAccentColor else TextSecondary,
                    modifier = Modifier.size(15.dp)
                )
            },
            onClick = onToggleSortFilterDrawer
        )
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onPickFolder)
            .padding(horizontal = 18.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(imageVector = Icons.Outlined.Folder, contentDescription = null, tint = TextMuted, modifier = Modifier.size(14.dp))
        Text(
            text = activeFolderName?.let { "/$it" } ?: "Tap to choose your Books folder",
            color = TextSecondary,
            fontSize = 11.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = if (activeFolderName == null) "Select" else "Change",
            color = AccentGold,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold
        )
    }

    Spacer(modifier = Modifier.height(6.dp))
    HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)
}

@Composable
internal fun LocalBookPickerFilterDrawer(
    visible: Boolean,
    sortMode: LocalBookSortMode,
    availableFormats: List<String>,
    selectedFormats: Set<String>,
    minSizeInput: String,
    minSizeInMb: Boolean,
    ignoreDuplicates: Boolean,
    importedBackupBookKeysCount: Int,
    onlyInBackup: Boolean,
    onSelectSortMode: (LocalBookSortMode) -> Unit,
    onToggleFormat: (String) -> Unit,
    onMinSizeInputChange: (String) -> Unit,
    onMinSizeInMbChange: (Boolean) -> Unit,
    onIgnoreDuplicatesChange: (Boolean) -> Unit,
    onOnlyInBackupChange: (Boolean) -> Unit
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF06070A))
                .padding(horizontal = 18.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("SORT BY", color = TextMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LocalBookSortMode.entries.forEach { mode ->
                    PickerMiniPill(label = mode.label, selected = sortMode == mode, onClick = { onSelectSortMode(mode) })
                }
            }

            Text("FORMAT", color = TextMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                availableFormats.forEach { ext ->
                    PickerMiniPill(label = ".$ext", selected = ext in selectedFormats, onClick = { onToggleFormat(ext) })
                }
            }

            Text("MIN FILE SIZE", color = TextMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .width(92.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color.White.copy(alpha = 0.06f))
                        .border(0.8.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(999.dp))
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    BasicTextField(
                        value = minSizeInput,
                        onValueChange = { raw -> if (raw.all { it.isDigit() || it == '.' }) onMinSizeInputChange(raw) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        textStyle = TextStyle(color = TextPrimary, fontSize = 12.5.sp),
                        cursorBrush = SolidColor(AccentGold),
                        decorationBox = { inner ->
                            if (minSizeInput.isEmpty()) Text("0", color = TextMuted, fontSize = 12.5.sp)
                            inner()
                        }
                    )
                }
                PickerMiniPill(label = "KB", selected = !minSizeInMb, onClick = { onMinSizeInMbChange(false) })
                PickerMiniPill(label = "MB", selected = minSizeInMb, onClick = { onMinSizeInMbChange(true) })
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.07f), thickness = 0.5.dp)

            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text(text = "Ignore same book files in different folders", color = TextPrimary, fontSize = 12.5.sp, modifier = Modifier.weight(1f))
                Switch(
                    checked = ignoreDuplicates,
                    onCheckedChange = onIgnoreDuplicatesChange,
                    colors = SwitchDefaults.colors(checkedThumbColor = OnAccentColor, checkedTrackColor = AccentGold)
                )
            }
            if (importedBackupBookKeysCount > 0) {
                HorizontalDivider(color = Color.White.copy(alpha = 0.07f), thickness = 0.5.dp)
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        text = "Only books in imported backup ($importedBackupBookKeysCount)",
                        color = TextPrimary,
                        fontSize = 12.5.sp,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = onlyInBackup,
                        onCheckedChange = onOnlyInBackupChange,
                        colors = SwitchDefaults.colors(checkedThumbColor = OnAccentColor, checkedTrackColor = AccentGold)
                    )
                }
            }
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)
        }
    }
}

@Composable
internal fun LocalBookPickerBody(
    isScanning: Boolean,
    activeFolderUri: String?,
    hasFilteredFolders: Boolean,
    pickerListState: LazyListState,
    flattenedRows: List<PickerListRow>,
    selectedUris: Set<String>,
    onPickFolder: () -> Unit,
    onToggleFolderSelection: (ScannedBookFolder) -> Unit,
    onToggleFileSelection: (String) -> Unit
) {
    when {
        isScanning -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(color = AccentGold, strokeWidth = 2.dp, modifier = Modifier.size(28.dp))
                    Text("Scanning folders...", color = TextSecondary, fontSize = 13.sp)
                }
            }
        }
        activeFolderUri == null -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(horizontal = 32.dp)
                ) {
                    Icon(imageVector = Icons.Outlined.Folder, contentDescription = null, tint = TextMuted, modifier = Modifier.size(40.dp))
                    Text("Choose your Books folder", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = "Main folder names become titles in your Library, and subfolders become groups automatically.",
                        color = TextSecondary,
                        fontSize = 12.5.sp
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(AccentGold)
                            .clickable(onClick = onPickFolder)
                            .padding(horizontal = 22.dp, vertical = 11.dp)
                    ) {
                        Text("Select Folder", color = OnAccentColor, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        !hasFilteredFolders -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(text = "No matching books found in this folder", color = TextSecondary, fontSize = 13.5.sp)
            }
        }
        else -> {
            LazyColumn(state = pickerListState, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
                items(
                    items = flattenedRows,
                    key = { it.stableKey },
                    contentType = { row ->
                        when (row) {
                            is PickerListRow.FolderHeader -> "folder_header"
                            is PickerListRow.SubGroupHeader -> "sub_group"
                            is PickerListRow.FileRow -> "file_row"
                            is PickerListRow.FolderDivider -> "divider"
                        }
                    }
                ) { row ->
                    when (row) {
                        is PickerListRow.FolderHeader -> {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onToggleFolderSelection(row.folder) }
                                    .padding(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(imageVector = Icons.Outlined.Folder, contentDescription = null, tint = AccentGold.copy(alpha = 0.9f), modifier = Modifier.size(20.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(text = row.folder.title, color = TextPrimary, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(text = row.metaSummary, color = TextMuted, fontSize = 11.sp)
                                }
                            }
                        }
                        is PickerListRow.SubGroupHeader -> {
                            Text(
                                text = "GROUP · ${row.subGroup.uppercase()}",
                                color = AccentGold.copy(alpha = 0.8f),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.6.sp,
                                modifier = Modifier.padding(start = 46.dp, end = 18.dp, top = 8.dp, bottom = 4.dp)
                            )
                        }
                        is PickerListRow.FileRow -> {
                            val file = row.file
                            val checked = file.uri in selectedUris
                            val alreadyInLib = row.alreadyImported
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onToggleFileSelection(file.uri) }
                                    .padding(start = 46.dp, end = 18.dp, top = 7.dp, bottom = 7.dp),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .padding(top = 2.dp)
                                        .size(18.dp)
                                        .clip(CircleShape)
                                        .background(if (checked) AccentGold else Color.Transparent)
                                        .border(
                                            width = 1.5.dp,
                                            color = when {
                                                checked -> AccentGold
                                                alreadyInLib -> AccentGold.copy(alpha = 0.55f)
                                                else -> Color.White.copy(alpha = 0.28f)
                                            },
                                            shape = CircleShape
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (checked) {
                                        Icon(imageVector = Icons.Default.Check, contentDescription = null, tint = OnAccentColor, modifier = Modifier.size(12.dp))
                                    }
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(
                                            text = file.fileName,
                                            color = if (alreadyInLib) TextSecondary else TextPrimary,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (alreadyInLib) {
                                            Text(text = "In Library", color = AccentGold, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                        }
                                    }
                                    Text(text = "${row.sizeLabel} · /${file.relativePath}", color = TextMuted, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                        is PickerListRow.FolderDivider -> {
                            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp, modifier = Modifier.padding(top = 6.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun LocalBookPickerBottomBar(
    isImporting: Boolean,
    selectedCount: Int,
    importProgressText: String,
    importProgressFraction: Float,
    onStartImport: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(colors = listOf(Color.Transparent, AmoledBlack.copy(alpha = 0.94f), AmoledBlack)))
            .navigationBarsPadding()
            .padding(horizontal = 18.dp, vertical = 14.dp)
    ) {
        if (isImporting) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = importProgressText.ifBlank { "Adding books to Library..." },
                    color = TextPrimary,
                    fontSize = 12.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                LinearProgressIndicator(
                    progress = { importProgressFraction.coerceIn(0f, 1f) },
                    color = AccentGold,
                    trackColor = Color.White.copy(alpha = 0.12f),
                    modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(999.dp))
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(999.dp))
                    .background(AccentGold)
                    .clickable(onClick = onStartImport)
                    .padding(vertical = 13.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Add $selectedCount Ebook${if (selectedCount == 1) "" else "s"} to Library",
                    color = OnAccentColor,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
internal fun PickerMiniPill(
    label: String,
    selected: Boolean,
    leadingIcon: (@Composable () -> Unit)? = null,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (selected) AccentGold else Color.Transparent)
            .border(width = 0.8.dp, color = if (selected) AccentGold else Color.White.copy(alpha = 0.14f), shape = RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        leadingIcon?.invoke()
        Text(text = label, color = if (selected) OnAccentColor else TextSecondary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
    }
}
