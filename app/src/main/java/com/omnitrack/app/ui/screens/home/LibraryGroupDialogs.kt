package com.omnitrack.app.ui.screens.home

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.filled.Delete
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.db.dto.MediaCardSummary
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.DarkSurface
import com.omnitrack.app.ui.theme.GlassBorder
import com.omnitrack.app.ui.theme.TextMuted
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary

@Composable
internal fun LibraryGroupDialogsHost(
    groupId: Long?,
    groupName: String?,
    selectedIds: Set<Long>,
    selectedChildGroupIds: Set<Long>,
    allGroups: List<com.omnitrack.app.data.db.entity.LibraryGroupEntity>,
    allMemberships: List<com.omnitrack.app.data.db.entity.LibraryGroupItemEntity>,
    allLibrary: List<MediaCardSummary>,
    memberItems: List<MediaCardSummary>,
    showBatchDeleteConfirm: Boolean,
    onDismissBatchDelete: () -> Unit,
    onConfirmBatchDelete: (Set<Long>) -> Unit,
    onConfirmBatchDeleteGroups: (Set<Long>, Set<Long>, Boolean) -> Unit,
    showNewSubgroupDialog: Boolean,
    onDismissNewSubgroup: () -> Unit,
    onConfirmNewSubgroup: (Long, String) -> Unit,
    showRenameDialog: Boolean,
    onDismissRename: () -> Unit,
    onConfirmRename: (Long, String) -> Unit,
    showDeleteConfirm: Boolean,
    onDismissDelete: () -> Unit,
    onConfirmDelete: (Long) -> Unit,
    showAddEntriesSheet: Boolean,
    onDismissAddEntries: () -> Unit,
    onConfirmAddEntries: (Long, Set<Long>) -> Unit
) {
    if (showBatchDeleteConfirm && selectedChildGroupIds.isNotEmpty()) {
        val containedCount = remember(selectedChildGroupIds, allGroups, allMemberships) {
            val toVisit = ArrayDeque<Long>(selectedChildGroupIds)
            val allTargetGroupIds = HashSet<Long>(selectedChildGroupIds)
            while (toVisit.isNotEmpty()) {
                val cur = toVisit.removeFirst()
                allGroups.forEach { g ->
                    if (g.parentGroupId == cur && allTargetGroupIds.add(g.id)) {
                        toVisit.add(g.id)
                    }
                }
            }
            allMemberships.asSequence()
                .filter { it.groupId in allTargetGroupIds }
                .map { it.mediaId }
                .toSet()
                .size
        }
        AlertDialog(
            onDismissRequest = onDismissBatchDelete,
            containerColor = AmoledBlack,
            title = {
                Text(
                    if (selectedIds.isNotEmpty()) {
                        "Delete ${selectedChildGroupIds.size} Subgroup(s) & ${selectedIds.size} Item(s)?"
                    } else {
                        "Delete ${selectedChildGroupIds.size} Selected Subgroup(s)?"
                    },
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = if (containedCount > 0) {
                        "These subgroups contain $containedCount entries (including nested subgroups). Delete only the subgroups and keep entries in your Library, or delete everything inside too?"
                    } else {
                        "The selected subgroups are empty."
                    },
                    fontSize = 13.sp,
                    color = TextSecondary
                )
            },
            confirmButton = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.End
                ) {
                    TextButton(
                        onClick = { onConfirmBatchDeleteGroups(selectedChildGroupIds, selectedIds, false) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Delete Groups Only", color = AccentGold, fontWeight = FontWeight.Bold)
                    }
                    if (containedCount > 0) {
                        TextButton(
                            onClick = { onConfirmBatchDeleteGroups(selectedChildGroupIds, selectedIds, true) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Delete Groups & Entries ($containedCount)", color = Color(0xFFEF4444), fontWeight = FontWeight.Bold)
                        }
                    }
                    TextButton(onClick = onDismissBatchDelete, modifier = Modifier.fillMaxWidth()) {
                        Text("Cancel", color = TextSecondary)
                    }
                }
            }
        )
    } else if (showBatchDeleteConfirm) {
        AlertDialog(
            onDismissRequest = onDismissBatchDelete,
            containerColor = AmoledBlack,
            title = {
                Text("Delete ${selectedIds.size} Selected Items?", color = TextPrimary, fontWeight = FontWeight.Bold)
            },
            text = {
                Text(
                    text = "This permanently removes the selected entries and their local notes/history from your OmniTrack Library.",
                    fontSize = 13.sp,
                    color = TextSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = { onConfirmBatchDelete(selectedIds) }) {
                    Text("Delete", color = Color(0xFFEF4444), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissBatchDelete) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }

    if (showNewSubgroupDialog && groupId != null) {
        var subNameInput by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = onDismissNewSubgroup,
            containerColor = DarkSurface,
            title = { Text("New Subgroup", color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = subNameInput,
                    onValueChange = { subNameInput = it },
                    singleLine = true,
                    placeholder = { Text("Subgroup name", color = TextMuted) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AccentGold,
                        unfocusedBorderColor = GlassBorder,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        cursorColor = AccentGold
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    enabled = subNameInput.trim().isNotBlank(),
                    onClick = { onConfirmNewSubgroup(groupId, subNameInput.trim()) }
                ) {
                    Text("Create", color = AccentGold, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissNewSubgroup) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }

    if (showRenameDialog && groupId != null && groupName != null) {
        var nameInput by remember(groupName) { mutableStateOf(groupName) }
        AlertDialog(
            onDismissRequest = onDismissRename,
            containerColor = DarkSurface,
            title = { Text("Rename Group", color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    singleLine = true,
                    placeholder = { Text("Group name", color = TextMuted) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AccentGold,
                        unfocusedBorderColor = GlassBorder,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        cursorColor = AccentGold
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    enabled = nameInput.trim().isNotBlank(),
                    onClick = { onConfirmRename(groupId, nameInput.trim()) }
                ) {
                    Text("Save", color = AccentGold, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissRename) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }

    if (showDeleteConfirm && groupId != null && groupName != null) {
        AlertDialog(
            onDismissRequest = onDismissDelete,
            containerColor = DarkSurface,
            title = { Text("Delete \"$groupName\"?", color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    text = "Entries inside this group will stay safe in your main Library and won't be deleted.",
                    color = TextSecondary,
                    fontSize = 13.5.sp
                )
            },
            confirmButton = {
                TextButton(onClick = { onConfirmDelete(groupId) }) {
                    Text("Delete Group", color = Color(0xFFEF4444), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissDelete) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }

    if (showAddEntriesSheet && groupId != null && groupName != null) {
        val currentMemberIds = remember(memberItems) { memberItems.map { it.id }.toSet() }
        AddEntriesToGroupSheet(
            groupName = groupName,
            allLibrary = allLibrary,
            alreadyInGroupIds = currentMemberIds,
            onAddSelected = { ids -> onConfirmAddEntries(groupId, ids) },
            onDismiss = onDismissAddEntries
        )
    }
}
