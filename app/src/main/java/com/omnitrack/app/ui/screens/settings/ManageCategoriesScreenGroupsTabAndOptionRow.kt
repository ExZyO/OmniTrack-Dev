package com.omnitrack.app.ui.screens.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.DarkSurfaceElevated
import com.omnitrack.app.ui.theme.OnAccentColor
import com.omnitrack.app.ui.theme.TextMuted
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary

@Composable
internal fun CategoryOptionSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(text = title, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(text = subtitle, color = TextSecondary, fontSize = 11.5.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = OnAccentColor,
                checkedTrackColor = AccentGold,
                uncheckedThumbColor = TextSecondary,
                uncheckedTrackColor = Color.White.copy(alpha = 0.12f)
            )
        )
    }
}

@Composable
internal fun ManageGroupsTabContent(
    groups: List<com.omnitrack.app.data.db.entity.LibraryGroupEntity>,
    memberships: List<com.omnitrack.app.data.db.entity.LibraryGroupItemEntity>,
    sortAZ: Boolean,
    listState: LazyListState = rememberLazyListState(),
    showNewInput: Boolean,
    newGroupName: String,
    onNewGroupNameChange: (String) -> Unit,
    onCreateGroup: (String) -> Unit,
    onRenameGroup: (Long, String) -> Unit,
    onDeleteGroup: (Long, Boolean) -> Unit
) {
    var renameTarget by remember { mutableStateOf<com.omnitrack.app.data.db.entity.LibraryGroupEntity?>(null) }
    var deleteTarget by remember { mutableStateOf<com.omnitrack.app.data.db.entity.LibraryGroupEntity?>(null) }

    val countsByGroupId = remember(memberships) {
        val m = HashMap<Long, Int>()
        memberships.forEach { entry ->
            m[entry.groupId] = (m[entry.groupId] ?: 0) + 1
        }
        m
    }
    val groupNameById = remember(groups) {
        groups.associate { it.id to it.name }
    }
    val orderedGroups = remember(groups, sortAZ) {
        if (sortAZ) groups.sortedBy { it.name.lowercase() }
        else groups.sortedByDescending { it.updatedAtMs }
    }
    var hasAppliedInitialGroupSort by remember { mutableStateOf(false) }
    LaunchedEffect(sortAZ) {
        if (!hasAppliedInitialGroupSort) {
            hasAppliedInitialGroupSort = true
        } else {
            // Wait until LazyColumn recomposes with the newly ordered items before scrolling,
            // otherwise Compose anchors to the previous first item's key (e.g. "86") and follows it down.
            androidx.compose.runtime.withFrameNanos {}
            listState.scrollToItem(0)
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp),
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
            text = "Library folders group series & nested subfolders separately from categories.",
            color = TextMuted,
            fontSize = 11.5.sp
        )
    }

    AnimatedVisibility(visible = showNewInput) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                BasicTextField(
                    value = newGroupName,
                    onValueChange = onNewGroupNameChange,
                    singleLine = true,
                    textStyle = TextStyle(color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                    cursorBrush = SolidColor(AccentGold),
                    decorationBox = { inner ->
                        if (newGroupName.isEmpty()) {
                            Text("Folder / group name...", color = TextMuted, fontSize = 14.sp)
                        }
                        inner()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .padding(vertical = 8.dp)
                )
                Text(
                    text = "Create",
                    color = if (newGroupName.trim().isNotEmpty()) AccentGold else TextMuted,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(enabled = newGroupName.trim().isNotEmpty()) {
                            onCreateGroup(newGroupName.trim())
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
            HorizontalDivider(color = AccentGold.copy(alpha = 0.55f), thickness = 0.8.dp)
        }
    }

    if (orderedGroups.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 32.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Default.FolderOpen, null, tint = TextMuted, modifier = Modifier.size(44.dp))
                Text("No library folders yet", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text("Tap + Add to create a folder for your series.", color = TextMuted, fontSize = 12.5.sp)
            }
        }
    } else {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            itemsIndexed(orderedGroups, key = { _, g -> g.id }) { _, grp ->
                val count = countsByGroupId[grp.id] ?: 0
                val parentLabel = grp.parentGroupId?.let { groupNameById[it] }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { renameTarget = grp }
                        .drawBehind {
                            drawLine(
                                color = Color.White.copy(alpha = 0.08f),
                                start = Offset(0f, size.height),
                                end = Offset(size.width, size.height),
                                strokeWidth = 1.dp.toPx()
                            )
                        }
                        .padding(vertical = 12.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.FolderOpen,
                        contentDescription = null,
                        tint = AccentGold,
                        modifier = Modifier.size(20.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = grp.name,
                            color = TextPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = buildString {
                                append(if (count == 1) "1 entry" else "$count entries")
                                if (!parentLabel.isNullOrBlank()) append(" · inside $parentLabel")
                            },
                            color = TextSecondary,
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = { deleteTarget = grp }, modifier = Modifier.size(38.dp)) {
                        Icon(
                            imageVector = Icons.Default.DeleteOutline,
                            contentDescription = "Delete Folder",
                            tint = Color(0xFFF87171),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }

    val rTarget = renameTarget
    if (rTarget != null) {
        var draft by remember(rTarget.id) { mutableStateOf(rTarget.name) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            containerColor = DarkSurfaceElevated,
            title = { Text("Rename Folder", color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                BasicTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    singleLine = true,
                    textStyle = TextStyle(color = TextPrimary, fontSize = 15.sp),
                    cursorBrush = SolidColor(AccentGold),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, AccentGold.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                )
            },
            confirmButton = {
                TextButton(
                    enabled = draft.trim().isNotBlank(),
                    onClick = {
                        onRenameGroup(rTarget.id, draft.trim())
                        renameTarget = null
                    }
                ) {
                    Text("Save", color = AccentGold, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }

    val dTarget = deleteTarget
    if (dTarget != null) {
        val count = countsByGroupId[dTarget.id] ?: 0
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            containerColor = AmoledBlack,
            title = { Text("Delete \"${dTarget.name}\"?", color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    text = if (count > 0) {
                        "This folder contains $count entries. Delete only the folder or delete everything inside too?"
                    } else {
                        "This folder is empty."
                    },
                    color = TextSecondary,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
                    TextButton(
                        onClick = {
                            onDeleteGroup(dTarget.id, false)
                            deleteTarget = null
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Delete Folder Only", color = AccentGold, fontWeight = FontWeight.Bold)
                    }
                    if (count > 0) {
                        TextButton(
                            onClick = {
                                onDeleteGroup(dTarget.id, true)
                                deleteTarget = null
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Delete Folder & Entries ($count)", color = Color(0xFFEF4444), fontWeight = FontWeight.Bold)
                        }
                    }
                    TextButton(onClick = { deleteTarget = null }, modifier = Modifier.fillMaxWidth()) {
                        Text("Cancel", color = TextSecondary)
                    }
                }
            }
        )
    }
}
