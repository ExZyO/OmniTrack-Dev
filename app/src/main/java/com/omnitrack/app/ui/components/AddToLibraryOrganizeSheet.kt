package com.omnitrack.app.ui.components

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.db.entity.CategoryEntity
import com.omnitrack.app.data.db.entity.LibraryGroupEntity
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.DarkSurface
import com.omnitrack.app.ui.theme.DarkSurfaceElevated
import com.omnitrack.app.ui.theme.GlassBorder
import com.omnitrack.app.ui.theme.TextMuted
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary

/**
 * Centered post-add / edit organization bottom sheet (multi-select Categories + multi-select Groups).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AddToLibraryOrganizeSheet(
    entryTitle: String,
    showCategoriesSection: Boolean,
    showGroupSection: Boolean,
    categories: List<CategoryEntity>,
    initialCategoryIds: Set<Long>,
    groups: List<LibraryGroupEntity>,
    initialGroupIds: Set<Long> = emptySet(),
    dismissLabel: String = "Skip",
    isFromDiscoveryQueue: Boolean = false,
    promptCategoriesInQueue: Boolean = true,
    promptGroupInQueue: Boolean = true,
    onTogglePromptCategoriesInQueue: ((Boolean) -> Unit)? = null,
    onTogglePromptGroupInQueue: ((Boolean) -> Unit)? = null,
    onCreateCategory: (String, (Long) -> Unit) -> Unit,
    onCreateGroup: (String, (Long) -> Unit) -> Unit,
    onConfirm: (selectedCategoryIds: Set<Long>, selectedGroupIds: Set<Long>) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedCategories by remember(initialCategoryIds) { mutableStateOf(initialCategoryIds) }
    var selectedGroupIds by remember(initialGroupIds) { mutableStateOf(initialGroupIds) }

    var showSearch by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }

    var showNewCategoryDialog by remember { mutableStateOf(false) }
    var showNewGroupDialog by remember { mutableStateOf(false) }

    val q = remember(searchQuery) { searchQuery.trim().lowercase() }
    val filteredCategories = remember(categories, q) {
        if (q.isEmpty()) categories else categories.filter { it.name.lowercase().contains(q) }
    }
    val filteredGroups = remember(groups, q) {
        if (q.isEmpty()) groups else groups.filter { it.name.lowercase().contains(q) }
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
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Box(
                    modifier = Modifier
                        .width(36.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.22f))
                )
            }

            // Evenly centered header with optional search icon on top right
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 40.dp)
            ) {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 44.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "Organize Added Entry",
                        color = TextPrimary,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = entryTitle,
                        color = TextSecondary,
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                }

                IconButton(
                    onClick = {
                        showSearch = !showSearch
                        if (!showSearch) searchQuery = ""
                    },
                    modifier = Modifier.align(Alignment.CenterEnd)
                ) {
                    Icon(
                        imageVector = if (showSearch) Icons.Default.Close else Icons.Default.Search,
                        contentDescription = if (showSearch) "Close Search" else "Search Categories and Groups",
                        tint = if (showSearch) AccentGold else TextSecondary
                    )
                }
            }

            if (isFromDiscoveryQueue && (onTogglePromptCategoriesInQueue != null || onTogglePromptGroupInQueue != null)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (onTogglePromptCategoriesInQueue != null) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (promptCategoriesInQueue) AccentGold.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.06f))
                                .border(
                                    width = 0.6.dp,
                                    color = if (promptCategoriesInQueue) AccentGold.copy(alpha = 0.5f) else GlassBorder,
                                    shape = RoundedCornerShape(8.dp)
                                )
                                .clickable { onTogglePromptCategoriesInQueue(!promptCategoriesInQueue) }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = "Queue Categories: ${if (promptCategoriesInQueue) "ON" else "OFF"}",
                                color = if (promptCategoriesInQueue) AccentGold else TextSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                    if (onTogglePromptGroupInQueue != null) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (promptGroupInQueue) AccentGold.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.06f))
                                .border(
                                    width = 0.6.dp,
                                    color = if (promptGroupInQueue) AccentGold.copy(alpha = 0.5f) else GlassBorder,
                                    shape = RoundedCornerShape(8.dp)
                                )
                                .clickable { onTogglePromptGroupInQueue(!promptGroupInQueue) }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = "Queue Groups: ${if (promptGroupInQueue) "ON" else "OFF"}",
                                color = if (promptGroupInQueue) AccentGold else TextSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(visible = showSearch) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    singleLine = true,
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = null,
                            tint = TextSecondary
                        )
                    },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Default.Close, contentDescription = "Clear", tint = TextSecondary)
                            }
                        }
                    },
                    placeholder = { Text("Filter categories and groups...", color = TextMuted) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AccentGold,
                        unfocusedBorderColor = GlassBorder,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        cursorColor = AccentGold
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                if (showCategoriesSection) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = "CATEGORIES",
                                color = TextSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.9.sp,
                                modifier = Modifier.align(Alignment.Center)
                            )
                            Text(
                                text = "+ New",
                                color = AccentGold,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { showNewCategoryDialog = true }
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }

                        if (filteredCategories.isEmpty()) {
                            Text(
                                text = if (q.isEmpty()) "No categories created yet" else "No matching categories",
                                color = TextMuted,
                                fontSize = 12.sp
                            )
                        } else {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                filteredCategories.forEach { cat ->
                                    val selected = cat.id in selectedCategories
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (selected) AccentGold else Color.White.copy(alpha = 0.06f))
                                            .clickable {
                                                selectedCategories = if (selected) {
                                                    selectedCategories - cat.id
                                                } else {
                                                    selectedCategories + cat.id
                                                }
                                            }
                                            .padding(horizontal = 12.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        if (selected) {
                                            Icon(
                                                imageVector = Icons.Default.Check,
                                                contentDescription = null,
                                                tint = AmoledBlack,
                                                modifier = Modifier.size(13.dp)
                                            )
                                        }
                                        Text(
                                            text = cat.name,
                                            color = if (selected) AmoledBlack else TextPrimary,
                                            fontSize = 12.5.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (showCategoriesSection && showGroupSection) {
                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)
                }

                if (showGroupSection) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = "GROUP",
                                color = TextSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.9.sp,
                                modifier = Modifier.align(Alignment.Center)
                            )
                            Text(
                                text = "+ New",
                                color = AccentGold,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { showNewGroupDialog = true }
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }

                        if (q.isEmpty()) {
                            GroupSelectionRow(
                                label = "None (Keep loose in Library)",
                                selected = selectedGroupIds.isEmpty(),
                                onClick = { selectedGroupIds = emptySet() }
                            )
                        }

                        if (filteredGroups.isEmpty() && q.isNotEmpty()) {
                            Text(
                                text = "No matching groups",
                                color = TextMuted,
                                fontSize = 12.sp
                            )
                        } else {
                            filteredGroups.forEach { grp ->
                                val isChecked = grp.id in selectedGroupIds
                                GroupSelectionRow(
                                    label = grp.name,
                                    selected = isChecked,
                                    onClick = {
                                        selectedGroupIds = if (isChecked) {
                                            selectedGroupIds - grp.id
                                        } else {
                                            selectedGroupIds + grp.id
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.White.copy(alpha = 0.08f),
                        contentColor = TextPrimary
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(46.dp)
                ) {
                    Text(dismissLabel, fontWeight = FontWeight.SemiBold)
                }
                Button(
                    onClick = { onConfirm(selectedCategories, selectedGroupIds) },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AccentGold,
                        contentColor = AmoledBlack
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(46.dp)
                ) {
                    Text("Save", fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    if (showNewCategoryDialog) {
        CreateQuickNameDialog(
            title = "New Category",
            placeholder = "Category name",
            onDismiss = { showNewCategoryDialog = false },
            onCreate = { name ->
                showNewCategoryDialog = false
                onCreateCategory(name) { createdId ->
                    if (createdId > 0L) selectedCategories = selectedCategories + createdId
                }
            }
        )
    }

    if (showNewGroupDialog) {
        CreateQuickNameDialog(
            title = "New Group",
            placeholder = "Group name",
            onDismiss = { showNewGroupDialog = false },
            onCreate = { name ->
                showNewGroupDialog = false
                onCreateGroup(name) { createdId ->
                    if (createdId > 0L) selectedGroupIds = selectedGroupIds + createdId
                }
            }
        )
    }
}

@Composable
private fun GroupSelectionRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) AccentGold.copy(alpha = 0.14f) else DarkSurfaceElevated)
            .border(
                width = if (selected) 1.dp else 0.dp,
                color = if (selected) AccentGold.copy(alpha = 0.6f) else Color.Transparent,
                shape = RoundedCornerShape(10.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = Icons.Default.Folder,
            contentDescription = null,
            tint = if (selected) AccentGold else TextMuted,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = label,
            color = if (selected) AccentGold else TextPrimary,
            fontSize = 13.5.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (selected) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = null,
                tint = AccentGold,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
fun CreateQuickNameDialog(
    title: String,
    placeholder: String,
    onDismiss: () -> Unit,
    onCreate: (String) -> Unit
) {
    var input by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = DarkSurface,
        title = { Text(title, color = TextPrimary, fontWeight = FontWeight.Bold) },
        text = {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                singleLine = true,
                placeholder = { Text(placeholder, color = TextMuted) },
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
                enabled = input.trim().isNotBlank(),
                onClick = { onCreate(input.trim()) }
            ) {
                Text("Create", color = AccentGold, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = TextSecondary)
            }
        }
    )
}
