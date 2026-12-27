package com.omnitrack.app.ui.screens.home

import com.omnitrack.app.ui.components.safeSheetInsets

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.omnitrack.app.data.db.dto.MediaCardSummary
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.DarkSurfaceCard
import com.omnitrack.app.ui.theme.GlassBorder
import com.omnitrack.app.ui.theme.TextMuted
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AddEntriesToGroupSheet(
    groupName: String,
    allLibrary: List<MediaCardSummary>,
    alreadyInGroupIds: Set<Long>,
    onAddSelected: (Set<Long>) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var search by remember { mutableStateOf("") }
    var selectedIds by remember { mutableStateOf(emptySet<Long>()) }

    val candidates = remember(allLibrary, alreadyInGroupIds, search) {
        val q = search.trim().lowercase()
        allLibrary
            .filter { it.id !in alreadyInGroupIds }
            .filter { item ->
                if (q.isBlank()) {
                    true
                } else {
                    val titleMatches = item.title.lowercase().contains(q)
                    val nativeTitle = item.nativeTitle
                    val nativeTitleMatches = nativeTitle != null && nativeTitle.lowercase().contains(q)
                    val searchAliases = item.searchAliases
                    val aliasesMatch = searchAliases != null && searchAliases.lowercase().contains(q)
                    titleMatches || nativeTitleMatches || aliasesMatch
                }
            }
            .sortedByDescending { it.lastUpdated }
    }

    ModalBottomSheet(

        modifier = Modifier.safeSheetInsets(),
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = AmoledBlack,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Box(
                    modifier = Modifier
                        .width(36.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.2f))
                )
            }

            Text(
                text = "Add Entries to \"$groupName\"",
                color = TextPrimary,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold
            )

            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                singleLine = true,
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = TextSecondary) },
                trailingIcon = {
                    if (search.isNotEmpty()) {
                        IconButton(onClick = { search = "" }) {
                            Icon(Icons.Default.Close, contentDescription = "Clear", tint = TextSecondary)
                        }
                    }
                },
                placeholder = { Text("Search library entries...", color = TextMuted) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = AccentGold,
                    unfocusedBorderColor = GlassBorder,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                    cursorColor = AccentGold
                ),
                modifier = Modifier.fillMaxWidth()
            )

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
            ) {
                items(candidates, key = { it.id }) { item ->
                    val checked = item.id in selectedIds
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                selectedIds = if (checked) selectedIds - item.id else selectedIds + item.id
                            }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(38.dp)
                                .aspectRatio(2f / 3f)
                                .clip(RoundedCornerShape(6.dp))
                                .background(DarkSurfaceCard)
                        ) {
                            GroupMemberThumbnail(item = item)
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.title,
                                color = TextPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                lineHeight = 18.sp,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = item.mediaType.displayName,
                                color = TextSecondary,
                                fontSize = 11.5.sp
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(if (checked) AccentGold else Color.Transparent)
                                .border(1.5.dp, if (checked) AccentGold else TextMuted, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            if (checked) {
                                Icon(Icons.Default.Check, contentDescription = null, tint = AmoledBlack, modifier = Modifier.size(14.dp))
                            }
                        }
                    }
                    HorizontalDivider(color = Color.White.copy(alpha = 0.06f), thickness = 0.5.dp)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White.copy(alpha = 0.08f), contentColor = TextPrimary),
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                ) {
                    Text("Cancel", fontWeight = FontWeight.SemiBold)
                }
                Button(
                    enabled = selectedIds.isNotEmpty(),
                    onClick = { onAddSelected(selectedIds) },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = AmoledBlack),
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                ) {
                    Text("Add (${selectedIds.size})", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
internal fun GroupMemberThumbnail(
    item: MediaCardSummary,
    modifier: Modifier = Modifier
) {
    val preferred = com.omnitrack.app.data.artwork.ArtworkModelResolver.preferredCover(item)
    val model = remember(preferred) {
        com.omnitrack.app.data.artwork.ArtworkModelResolver.toCoilModel(preferred, preferGridThumbnail = true)
    }
    var failed by remember(model) { mutableStateOf(false) }

    if (model != null && !failed) {
        AsyncImage(
            model = model,
            contentDescription = item.title,
            contentScale = ContentScale.Crop,
            onError = { failed = true },
            modifier = modifier.fillMaxSize()
        )
    } else if (item.mediaType == MediaType.FANFICTION) {
        com.omnitrack.app.ui.components.FanficTypographicCover(
            title = item.title,
            author = item.bookAuthor,
            primaryFandom = item.fanficPrimaryFandom,
            sourceSite = item.fanficSourceSite,
            ratingCode = item.fanficRating,
            wordCount = item.fanficWordCount,
            isCrossover = item.fanficIsCrossover,
            compact = true,
            modifier = modifier.fillMaxSize()
        )
    } else {
        com.omnitrack.app.ui.components.EditorialTypographicCover(
            title = item.title,
            author = item.bookAuthor,
            badgeLabel = com.omnitrack.app.ui.components.resolveEditorialCoverBadge(
                mediaType = item.mediaType,
                isCustomEntry = item.isCustomEntry,
                localEpubUri = item.localEpubUri,
                platform = item.platform
            ),
            footerLabel = item.mediaType.displayName,
            compact = true,
            mini = true,
            modifier = modifier.fillMaxSize()
        )
    }
}
