package com.omnitrack.app.ui.screens.reader

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.data.reader.CustomFontFamilyInfo
import com.omnitrack.app.data.reader.CustomFontFolderLoader
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.OnAccentColor
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import kotlinx.coroutines.launch

/**
 * Full-featured OLED Custom Fonts Manager reachable from both Reader Settings and the in-reader
 * Typography & Reading sheet:
 * - Multi-select import of individual `.ttf` / `.otf` files
 * - Link, change, or disconnect a custom fonts folder
 * - Single-tap remove, multi-select batch remove, or Remove All with confirmation
 * - Automatic fallback to Book default when the currently active font is removed
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CustomFontsManagerSheet(
    settings: ReaderThemeSettings,
    onCommitSettings: (ReaderThemeSettings) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val fontChangeVersion by CustomFontFolderLoader.changeVersion.collectAsState()

    var families by remember { mutableStateOf<List<CustomFontFamilyInfo>>(emptyList()) }
    var isSelectionMode by remember { mutableStateOf(false) }
    var selectedFamilies by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showRemoveAllConfirm by remember { mutableStateOf(false) }
    var showDisconnectFolderConfirm by remember { mutableStateOf(false) }
    var isBusy by remember { mutableStateOf(false) }

    BackHandler {
        if (isSelectionMode) {
            isSelectionMode = false
            selectedFamilies = emptySet()
        } else {
            onDismiss()
        }
    }

    LaunchedEffect(settings.customFontFolderUri, settings.hiddenCustomFontFamilies, fontChangeVersion) {
        families = CustomFontFolderLoader.listAllCustomFontFamilies(
            context = context,
            folderUriStr = settings.customFontFolderUri,
            hiddenFamilies = settings.hiddenCustomFontFamilies
        )
        val liveKeys = families.mapTo(HashSet()) { it.familyName.lowercase() }
        selectedFamilies = selectedFamilies.filterTo(LinkedHashSet()) { it in liveKeys }
        if (families.isEmpty()) isSelectionMode = false
    }

    val importFilesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        isBusy = true
        scope.launch {
            val result = CustomFontFolderLoader.importFontFiles(context, uris)
            if (result.importedFamilies.isNotEmpty()) {
                val importedNorms = result.importedFamilies.mapTo(HashSet()) { it.lowercase() }
                val nextHidden = settings.hiddenCustomFontFamilies - importedNorms
                if (nextHidden != settings.hiddenCustomFontFamilies) {
                    onCommitSettings(settings.copy(hiddenCustomFontFamilies = nextHidden))
                }
            }
            isBusy = false
            val msg = when {
                result.importedCount > 0 && result.skippedCount > 0 ->
                    "Imported ${result.importedCount} font file(s), skipped ${result.skippedCount} unsupported file(s)"
                result.importedCount > 0 ->
                    "Imported ${result.importedCount} font file(s)"
                else ->
                    "No valid .ttf or .otf font files selected"
            }
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        }
    }

    val linkFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        onCommitSettings(
            settings.copy(
                customFontFolderUri = uri.toString(),
                hiddenCustomFontFamilies = emptySet()
            )
        )
        Toast.makeText(context, "Custom fonts folder connected", Toast.LENGTH_SHORT).show()
    }

    fun performRemove(targetFamilies: Collection<String>) {
        if (targetFamilies.isEmpty() || isBusy) return
        isBusy = true
        scope.launch {
            val hiddenAdded = CustomFontFolderLoader.removeFontFamilies(
                context = context,
                familyNames = targetFamilies,
                folderUriStr = settings.customFontFolderUri
            )
            val nextOverride = CustomFontFolderLoader.resolveActiveFontAfterRemoval(
                currentOverrideFontName = settings.overrideFontName,
                removedFamilies = targetFamilies
            )
            val nextHidden = settings.hiddenCustomFontFamilies + hiddenAdded
            if (nextOverride != settings.overrideFontName || nextHidden != settings.hiddenCustomFontFamilies) {
                onCommitSettings(
                    settings.copy(
                        overrideFontName = nextOverride,
                        hiddenCustomFontFamilies = nextHidden
                    )
                )
            }
            selectedFamilies = emptySet()
            isSelectionMode = false
            isBusy = false
            val count = targetFamilies.size
            Toast.makeText(
                context,
                if (count == 1) "Removed ${targetFamilies.first()}" else "Removed $count custom fonts",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.65f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            ),
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.84f)
                .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
                .background(AmoledBlack)
                .statusBarsPadding()
                .displayCutoutPadding()
                .navigationBarsPadding()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
                .padding(horizontal = 20.dp, vertical = 14.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Custom Fonts",
                    color = TextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = TextPrimary)
                }
            }
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)
            Spacer(Modifier.height(12.dp))

            // Primary Add Actions (Import multiple files OR Link folder)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(AccentGold)
                        .clickable(enabled = !isBusy) { importFilesLauncher.launch(arrayOf("*/*")) },
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = null, tint = OnAccentColor, modifier = Modifier.size(17.dp))
                        Text("Import .ttf / .otf", color = OnAccentColor, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White.copy(alpha = 0.08f))
                        .clickable(enabled = !isBusy) { linkFolderLauncher.launch(null) },
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Outlined.FolderOpen, contentDescription = null, tint = TextPrimary, modifier = Modifier.size(16.dp))
                        Text(
                            text = if (settings.customFontFolderUri.isNullOrBlank()) "Link Folder" else "Change Folder",
                            color = TextPrimary,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            // Linked folder status + disconnect action
            if (!settings.customFontFolderUri.isNullOrBlank()) {
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White.copy(alpha = 0.05f))
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Fonts folder connected",
                        color = TextSecondary,
                        fontSize = 12.sp,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "Disconnect",
                        color = Color(0xFFF87171),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clickable(enabled = !isBusy) { showDisconnectFolderConfirm = true }
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            // Installed fonts section header + Select / Remove All controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "INSTALLED (${families.size})",
                    color = TextSecondary.copy(alpha = 0.65f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp
                )
                if (families.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (isSelectionMode) {
                            val allSelected = selectedFamilies.size == families.size
                            Text(
                                text = if (allSelected) "Select None" else "Select All",
                                color = AccentGold,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clickable {
                                    selectedFamilies = if (allSelected) emptySet()
                                    else families.mapTo(LinkedHashSet()) { it.familyName.lowercase() }
                                }
                            )
                            Text(
                                text = "Done",
                                color = TextSecondary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clickable {
                                    isSelectionMode = false
                                    selectedFamilies = emptySet()
                                }
                            )
                        } else {
                            Text(
                                text = "Select",
                                color = AccentGold,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clickable { isSelectionMode = true }
                            )
                            Text(
                                text = "Remove All",
                                color = Color(0xFFF87171),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clickable(enabled = !isBusy) { showRemoveAllConfirm = true }
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (families.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 36.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No custom fonts added yet. Import one or multiple .ttf / .otf files, or link a fonts folder above.",
                            color = TextSecondary.copy(alpha = 0.72f),
                            fontSize = 13.sp,
                            lineHeight = 19.sp
                        )
                    }
                } else {
                    families.forEach { info ->
                        val normKey = info.familyName.lowercase()
                        val isActive = (settings.overrideFontName ?: "").equals(info.familyName, ignoreCase = true)
                        val isChecked = normKey in selectedFamilies
                        val sourceLabel = when {
                            info.fromImported && info.fromFolder -> "Imported + Folder"
                            info.fromImported -> "Imported"
                            else -> "Folder"
                        }
                        val styleLabel = if (info.variantCount == 1) "1 style" else "${info.variantCount} styles"

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    when {
                                        isSelectionMode && isChecked -> AccentGold.copy(alpha = 0.12f)
                                        !isSelectionMode && isActive -> AccentGold.copy(alpha = 0.10f)
                                        else -> Color.Transparent
                                    }
                                )
                                .combinedClickable(
                                    onClick = {
                                        if (isSelectionMode) {
                                            selectedFamilies = if (isChecked) selectedFamilies - normKey else selectedFamilies + normKey
                                        } else {
                                            onCommitSettings(settings.copy(overrideFontName = info.familyName))
                                        }
                                    },
                                    onLongClick = {
                                        isSelectionMode = true
                                        selectedFamilies = selectedFamilies + normKey
                                    }
                                )
                                .padding(horizontal = 10.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (isSelectionMode) {
                                Checkbox(
                                    checked = isChecked,
                                    onCheckedChange = { checked ->
                                        selectedFamilies = if (checked) selectedFamilies + normKey else selectedFamilies - normKey
                                    },
                                    colors = CheckboxDefaults.colors(
                                        checkedColor = AccentGold,
                                        uncheckedColor = TextSecondary,
                                        checkmarkColor = OnAccentColor
                                    ),
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(Modifier.width(12.dp))
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = info.familyName,
                                    color = if (isActive) AccentGold else TextPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "$sourceLabel \u00B7 $styleLabel",
                                    color = TextSecondary.copy(alpha = 0.72f),
                                    fontSize = 11.5.sp
                                )
                            }
                            if (!isSelectionMode) {
                                if (isActive) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = "Active font",
                                        tint = AccentGold,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                }
                                IconButton(
                                    onClick = { performRemove(listOf(info.familyName)) },
                                    enabled = !isBusy,
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.DeleteOutline,
                                        contentDescription = "Remove ${info.familyName}",
                                        tint = TextSecondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                        HorizontalDivider(color = Color.White.copy(alpha = 0.06f), thickness = 0.5.dp)
                    }
                }

                if (!settings.customFontFolderUri.isNullOrBlank() && settings.hiddenCustomFontFamilies.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "Restore ${settings.hiddenCustomFontFamilies.size} hidden folder font(s)",
                        color = AccentGold,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clickable {
                                onCommitSettings(settings.copy(hiddenCustomFontFamilies = emptySet()))
                                Toast.makeText(context, "Restored hidden folder fonts", Toast.LENGTH_SHORT).show()
                            }
                            .padding(vertical = 8.dp)
                    )
                }
            }

            // Bottom batch delete bar in selection mode
            if (isSelectionMode && selectedFamilies.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                val targets = families.filter { it.familyName.lowercase() in selectedFamilies }.map { it.familyName }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFFDC2626))
                        .clickable(enabled = !isBusy) { performRemove(targets) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Remove Selected (${targets.size})",
                        color = Color.White,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }

    if (showRemoveAllConfirm) {
        AlertDialog(
            onDismissRequest = { showRemoveAllConfirm = false },
            containerColor = AmoledBlack,
            titleContentColor = TextPrimary,
            textContentColor = TextSecondary,
            title = { Text("Remove All Custom Fonts?") },
            text = {
                Text("This removes all imported custom fonts from OmniTrack and hides any fonts from a linked folder. Your original files in Downloads or device storage stay untouched.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showRemoveAllConfirm = false
                        performRemove(families.map { it.familyName })
                    }
                ) {
                    Text("Remove All", color = Color(0xFFF87171), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showRemoveAllConfirm = false }) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }

    if (showDisconnectFolderConfirm) {
        AlertDialog(
            onDismissRequest = { showDisconnectFolderConfirm = false },
            containerColor = AmoledBlack,
            titleContentColor = TextPrimary,
            textContentColor = TextSecondary,
            title = { Text("Disconnect Custom Fonts Folder?") },
            text = {
                Text("Fonts loaded from this folder will no longer appear in OmniTrack. Any fonts imported directly stay available, and your original folder files are untouched.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDisconnectFolderConfirm = false
                        val folderOnlyFamilies = families.filter { it.fromFolder && !it.fromImported }.map { it.familyName }
                        val oldUri = settings.customFontFolderUri
                        scope.launch {
                            CustomFontFolderLoader.disconnectFontFolderCache(context, oldUri)
                            val nextOverride = CustomFontFolderLoader.resolveActiveFontAfterRemoval(
                                currentOverrideFontName = settings.overrideFontName,
                                removedFamilies = folderOnlyFamilies
                            )
                            onCommitSettings(
                                settings.copy(
                                    customFontFolderUri = null,
                                    hiddenCustomFontFamilies = emptySet(),
                                    overrideFontName = nextOverride
                                )
                            )
                            Toast.makeText(context, "Fonts folder disconnected", Toast.LENGTH_SHORT).show()
                        }
                    }
                ) {
                    Text("Disconnect", color = Color(0xFFF87171), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDisconnectFolderConfirm = false }) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }
}
