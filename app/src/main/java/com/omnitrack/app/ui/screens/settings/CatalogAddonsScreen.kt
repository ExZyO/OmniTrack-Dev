package com.omnitrack.app.ui.screens.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.omnitrack.app.OmniTrackApplication
import com.omnitrack.app.data.addons.CatalogAddonRepository
import com.omnitrack.app.data.preferences.CatalogAddonsSettings
import com.omnitrack.app.data.preferences.InstalledCatalogAddon
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.DarkSurfaceElevated
import com.omnitrack.app.ui.theme.GlassBorder
import com.omnitrack.app.ui.theme.TextMuted
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@Composable
fun CatalogAddonsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val app = remember(context) { context.applicationContext as OmniTrackApplication }
    val prefManager = app.preferenceManager
    val scope = rememberCoroutineScope()

    val settings by prefManager.catalogAddonsSettings.collectAsState(initial = CatalogAddonsSettings())
    var urlInput by remember { mutableStateOf("") }
    var isInstalling by remember { mutableStateOf(false) }
    var isRefreshing by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    val currentAddons = remember { mutableStateListOf<InstalledCatalogAddon>() }
    var isDraggingAny by remember { mutableStateOf(false) }

    LaunchedEffect(settings.addons) {
        if (!isDraggingAny && currentAddons.toList() != settings.addons) {
            currentAddons.clear()
            currentAddons.addAll(settings.addons)
        }
    }

    val lazyListState = rememberLazyListState()
    val reorderableState = rememberReorderableLazyListState(lazyListState) { from, to ->
        val fromIdx = currentAddons.indexOfFirst { it.id == from.key }
        val toIdx = currentAddons.indexOfFirst { it.id == to.key }
        if (fromIdx >= 0 && toIdx >= 0 && fromIdx != toIdx) {
            currentAddons.apply { add(toIdx, removeAt(fromIdx)) }
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    fun persistOrder() {
        val snapshot = currentAddons.toList()
        CatalogAddonRepository.clearRailsCache()
        scope.launch {
            prefManager.updateCatalogAddonsSettings { it.copy(addons = snapshot) }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AmoledBlack)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 16.dp, top = 6.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextPrimary)
            }
            Text(
                text = "Catalog Addons",
                color = TextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (currentAddons.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White.copy(alpha = 0.08f))
                        .clickable(enabled = !isRefreshing) {
                            scope.launch {
                                isRefreshing = true
                                statusMessage = "Refreshing manifests..."
                                var okCount = 0
                                val refreshed = currentAddons.map { existing ->
                                    val res = CatalogAddonRepository.fetchManifest(existing.manifestUrl)
                                    res.getOrNull()?.copy(
                                        enabled = existing.enabled,
                                        showOnHome = existing.showOnHome,
                                        showInDiscover = existing.showInDiscover
                                    )?.also { okCount++ } ?: existing
                                }
                                CatalogAddonRepository.clearRailsCache()
                                prefManager.updateCatalogAddonsSettings { it.copy(addons = refreshed) }
                                statusMessage = "Refreshed $okCount addon${if (okCount == 1) "" else "s"}"
                                isRefreshing = false
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    if (isRefreshing) {
                        CircularProgressIndicator(color = AccentGold, strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                    } else {
                        Text("Refresh", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)

        LazyColumn(
            state = lazyListState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 32.dp)
        ) {
            if (!statusMessage.isNullOrBlank()) {
                item(key = "status_msg") {
                    Text(
                        text = statusMessage!!,
                        color = AccentGold,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                    )
                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)
                }
            }

            item(key = "add_manifest_section") {
                Column {
                    Text(
                        text = "ADD MANIFEST URL",
                        color = TextMuted,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.9.sp,
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 8.dp)
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = urlInput,
                            onValueChange = { urlInput = it },
                            placeholder = { Text("https://.../manifest.json", color = TextMuted, fontSize = 12.5.sp) },
                            singleLine = true,
                            shape = RoundedCornerShape(8.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = AccentGold,
                                unfocusedBorderColor = GlassBorder,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(AccentGold)
                                .clickable(enabled = !isInstalling && urlInput.isNotBlank()) {
                                    scope.launch {
                                        isInstalling = true
                                        statusMessage = "Validating manifest..."
                                        val res = CatalogAddonRepository.fetchManifest(urlInput)
                                        res.fold(
                                            onSuccess = { addon ->
                                                CatalogAddonRepository.clearRailsCache()
                                                prefManager.updateCatalogAddonsSettings { cur ->
                                                    val withoutDup = cur.addons.filterNot {
                                                        it.id == addon.id || it.manifestUrl == addon.manifestUrl
                                                    }
                                                    cur.copy(addons = withoutDup + addon)
                                                }
                                                urlInput = ""
                                                statusMessage = "Installed ${addon.name} (${addon.catalogs.size} catalogs)"
                                                Toast.makeText(context, "Added ${addon.name}", Toast.LENGTH_SHORT).show()
                                            },
                                            onFailure = { err ->
                                                statusMessage = err.message ?: "Could not load manifest"
                                            }
                                        )
                                        isInstalling = false
                                    }
                                }
                                .padding(horizontal = 14.dp, vertical = 14.dp)
                        ) {
                            if (isInstalling) {
                                CircularProgressIndicator(color = Color.Black, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                            } else {
                                Text("Add", color = Color.Black, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)

                    Text(
                        text = "INSTALLED ADDONS",
                        color = TextMuted,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.9.sp,
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 4.dp)
                    )

                    if (currentAddons.size > 1) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Info,
                                contentDescription = null,
                                tint = TextMuted,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = "Drag \u2261 on the right to reorder addon priority for Home & Discover.",
                                color = TextMuted,
                                fontSize = 11.5.sp
                            )
                        }
                    }
                }
            }

            if (currentAddons.isEmpty()) {
                item(key = "empty_addons") {
                    Text(
                        text = "No catalog addons installed yet",
                        color = TextMuted,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp)
                    )
                }
            } else {
                itemsIndexed(
                    items = currentAddons,
                    key = { _, addon -> addon.id }
                ) { idx, addon ->
                    val displayRank = if (!addon.enabled) "OFF" else "#${idx + 1}"
                    ReorderableItem(reorderableState, key = addon.id) { isDragging ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .zIndex(if (isDragging) 10f else 1f)
                                .padding(horizontal = 12.dp, vertical = 2.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isDragging) DarkSurfaceElevated else Color.Transparent)
                                .border(
                                    width = 1.dp,
                                    color = if (isDragging) AccentGold.copy(alpha = 0.65f) else Color.Transparent,
                                    shape = RoundedCornerShape(10.dp)
                                )
                                .drawBehind {
                                    if (!isDragging && idx < currentAddons.lastIndex) {
                                        drawLine(
                                            color = Color.White.copy(alpha = 0.08f),
                                            start = Offset(8.dp.toPx(), size.height),
                                            end = Offset(size.width - 8.dp.toPx(), size.height),
                                            strokeWidth = 0.5.dp.toPx()
                                        )
                                    }
                                }
                                .padding(horizontal = 8.dp, vertical = 12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                // Rank indicator (1:1 Artwork Priority style)
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(
                                            when {
                                                !addon.enabled -> Color.White.copy(alpha = 0.04f)
                                                idx == 0 || isDragging -> AccentGold.copy(alpha = 0.18f)
                                                else -> Color.White.copy(alpha = 0.06f)
                                            }
                                        )
                                        .padding(horizontal = 7.dp, vertical = 3.dp)
                                ) {
                                    Text(
                                        text = displayRank,
                                        color = when {
                                            !addon.enabled -> TextMuted
                                            idx == 0 || isDragging -> AccentGold
                                            else -> TextSecondary
                                        },
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Black,
                                        letterSpacing = 0.5.sp
                                    )
                                }

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = addon.name,
                                        color = if (addon.enabled) TextPrimary else TextMuted,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = buildString {
                                            val browseCount = addon.catalogs.count { !it.isSearchOnly }
                                            append("$browseCount catalog${if (browseCount == 1) "" else "s"}")
                                            if (addon.supportsMeta) append(" \u00B7 Metadata")
                                        },
                                        color = TextMuted,
                                        fontSize = 11.5.sp
                                    )
                                }

                                Switch(
                                    checked = addon.enabled,
                                    onCheckedChange = { on ->
                                        CatalogAddonRepository.clearRailsCache()
                                        scope.launch {
                                            prefManager.updateCatalogAddonsSettings { cur ->
                                                cur.copy(addons = cur.addons.map {
                                                    if (it.id == addon.id) it.copy(enabled = on) else it
                                                })
                                            }
                                        }
                                    },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = AmoledBlack,
                                        checkedTrackColor = AccentGold
                                    )
                                )

                                IconButton(
                                    onClick = {},
                                    modifier = Modifier
                                        .size(34.dp)
                                        .draggableHandle(
                                            onDragStarted = {
                                                isDraggingAny = true
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            },
                                            onDragStopped = {
                                                isDraggingAny = false
                                                persistOrder()
                                            }
                                        )
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.DragHandle,
                                        contentDescription = "Reorder",
                                        tint = if (isDragging) AccentGold else TextMuted,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(8.dp))

                            // Clean flat action strip: Discover/Home toggles + Configure + Copy URL + Remove
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                    if (addon.enabled) {
                                        AddonPlacementToggle(
                                            label = "Discover",
                                            active = addon.showInDiscover,
                                            onClick = {
                                                CatalogAddonRepository.clearRailsCache()
                                                scope.launch {
                                                    prefManager.updateCatalogAddonsSettings { cur ->
                                                        cur.copy(addons = cur.addons.map {
                                                            if (it.id == addon.id) it.copy(showInDiscover = !it.showInDiscover) else it
                                                        })
                                                    }
                                                }
                                            }
                                        )
                                        AddonPlacementToggle(
                                            label = "Home",
                                            active = addon.showOnHome,
                                            onClick = {
                                                CatalogAddonRepository.clearRailsCache()
                                                scope.launch {
                                                    prefManager.updateCatalogAddonsSettings { cur ->
                                                        cur.copy(addons = cur.addons.map {
                                                            if (it.id == addon.id) it.copy(showOnHome = !it.showOnHome) else it
                                                        })
                                                    }
                                                }
                                            }
                                        )
                                    }
                                }

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        modifier = Modifier
                                            .clickable {
                                                val configUrl = CatalogAddonRepository.buildConfigureUrl(addon.manifestUrl)
                                                runCatching {
                                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(configUrl)))
                                                }.onFailure {
                                                    Toast.makeText(context, "Could not open addon settings", Toast.LENGTH_SHORT).show()
                                                }
                                            }
                                            .padding(vertical = 4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Tune,
                                            contentDescription = "Configure Addon",
                                            tint = AccentGold,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = "Configure",
                                            color = AccentGold,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }

                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        modifier = Modifier
                                            .clickable {
                                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                                clipboard.setPrimaryClip(ClipData.newPlainText("${addon.name} Manifest", addon.manifestUrl))
                                                Toast.makeText(context, "Manifest URL copied", Toast.LENGTH_SHORT).show()
                                            }
                                            .padding(vertical = 4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.ContentCopy,
                                            contentDescription = "Copy Manifest URL",
                                            tint = TextSecondary,
                                            modifier = Modifier.size(13.dp)
                                        )
                                        Text(
                                            text = "Copy",
                                            color = TextSecondary,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }

                                    IconButton(
                                        onClick = {
                                            CatalogAddonRepository.clearRailsCache()
                                            scope.launch {
                                                prefManager.updateCatalogAddonsSettings { cur ->
                                                    cur.copy(addons = cur.addons.filterNot { it.id == addon.id })
                                                }
                                                statusMessage = "Removed ${addon.name}"
                                            }
                                        },
                                        modifier = Modifier.size(26.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = "Remove",
                                            tint = TextMuted,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item(key = "options_section") {
                Column {
                    Spacer(modifier = Modifier.height(6.dp))
                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)

                    Text(
                        text = "OPTIONS",
                        color = TextMuted,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.9.sp,
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 6.dp)
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Use Addons for Details Metadata",
                            color = TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Switch(
                            checked = settings.useAddonsForDetailsMeta,
                            onCheckedChange = { on ->
                                scope.launch { prefManager.updateCatalogAddonsSettings { it.copy(useAddonsForDetailsMeta = on) } }
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = AmoledBlack,
                                checkedTrackColor = AccentGold
                            )
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AddonPlacementToggle(
    label: String,
    active: Boolean,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(IntrinsicSize.Max)
            .clickable(onClick = onClick)
            .padding(top = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = label,
            color = if (active) TextPrimary else TextMuted,
            fontSize = 12.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            softWrap = false
        )
        Spacer(modifier = Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp)
                .background(if (active) AccentGold else Color.Transparent)
        )
    }
}
