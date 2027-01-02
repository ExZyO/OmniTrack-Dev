package com.omnitrack.app.ui.screens.detail.components

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Label
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Reply
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.omnitrack.app.OmniTrackApplication
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.ui.theme.AccentArctic
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.DarkSurfaceElevated
import com.omnitrack.app.ui.theme.GlassBorder
import com.omnitrack.app.ui.theme.OnAccentColor
import com.omnitrack.app.ui.theme.TextMuted
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import kotlinx.coroutines.launch


enum class CommentSortOrder(val displayName: String, val apiValue: String) {
    NEWEST("Newest", "newest"),
    OLDEST("Oldest", "oldest"),
    HIGHEST_RATED("Highest Rated", "highest_rated"),
    LOWEST_RATED("Lowest Rated", "lowest_rated")
}

/**
 * Single node in a threaded discussion hierarchy.
 */
data class DiscussionComment(
    val id: String,
    val author: String,
    val authorAvatarUrl: String? = null,
    val anilistUserId: Int? = null,
    val tag: String? = null, // e.g. "Ep 1", "Ch 5", "General"
    val content: String,
    val timeAgo: String,
    val upvotes: Int = 0,
    val downvotes: Int = 0,
    val parentId: String? = null,
    val replies: List<DiscussionComment> = emptyList(),
    val replyCount: Int = 0,
    val depth: Int = 0
)

/**
 * Flattened comment element for linear rendering (prevents nested LazyColumn scroll crashes).
 */
data class FlattenedCommentNode(
    val comment: DiscussionComment,
    val depth: Int,
    val isCollapsed: Boolean,
    val totalChildReplies: Int
)

/**
 * 1:1 Dartotsu-grade Threaded Discussion:
 * - Pure Unboxed AMOLED `#000000` design.
 * - Dartotsu Like/Dislike capsule (Thumbs Up, score, Thumbs Down).
 * - Dartotsu 3-line sort button (Newest, Oldest, Highest Rated, Lowest Rated).
 * - 3-dots comment options menu (Copy Text, Edit, Delete, Report).
 * - Full composer bottom toolbar: [ Tag ], [ Spoiler ], [ GIF ] via Klipy, Send.
 * - Long-press comment body to copy text to clipboard.
 * - Multi-season comment isolation.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailCommentsSection(
    mediaType: MediaType,
    mediaTitle: String,
    episodeOrChapterCount: Int? = null,
    comments: List<DiscussionComment>? = null,
    isLoading: Boolean = false,
    seasons: List<com.omnitrack.app.data.model.MediaSeason> = emptyList(),
    selectedSeasonNumber: Int = 1,
    currentUsername: String? = null,
    onSeasonSelect: ((Int) -> Unit)? = null,
    onPostComment: ((content: String, tag: String?, parentId: String?) -> Unit)? = null,
    onEditComment: ((commentId: String, newContent: String) -> Unit)? = null,
    onDeleteComment: ((commentId: String) -> Unit)? = null,
    onVote: ((commentId: String, voteType: Int) -> Unit)? = null,
    onUserClick: ((String, Int?) -> Unit)? = null,
    onTagSelect: ((Int?) -> Unit)? = null,
    onSortChange: ((String) -> Unit)? = null,
    onLoadReplies: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val focusManager = LocalFocusManager.current
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as OmniTrackApplication }
    val prefManager = app.preferenceManager
    val scope = rememberCoroutineScope()
    val hasAcceptedDantotsuRules by prefManager.hasAcceptedDantotsuRules.collectAsState(
        initial = PreferenceManager.cachedHasAcceptedDantotsuRules
    )
    var showDantotsuRulesDialog by remember { mutableStateOf(false) }
    var dantotsuRulesChecked by remember { mutableStateOf(false) }

    // Dynamic Filter Rail: "Ep" for Anime/Shows, "Ch" for Manga/Novels (1:1 Dartotsu parity: tag 1..N, null for All)
    val tagPrefix = if (mediaType == MediaType.MANGA || mediaType == MediaType.NOVEL) "Ch" else "Ep"
    val seasonEpCount = seasons.firstOrNull { it.seasonNumber == selectedSeasonNumber }?.episodeCount?.takeIf { it > 0 }
        ?: episodeOrChapterCount
        ?: 24
    val totalCount = seasonEpCount.coerceIn(1, 2000)
    val availableTags = remember(tagPrefix, totalCount, selectedSeasonNumber) {
        listOf("All") + (1..totalCount).map { "$tagPrefix $it" }
    }
    var selectedTag by remember(mediaTitle, selectedSeasonNumber) { mutableStateOf("All") }
    var sortOrder by remember { mutableStateOf(CommentSortOrder.NEWEST) }
    var sortMenuExpanded by remember { mutableStateOf(false) }

    // Active working list of comments (optimistic updates on post/reply)
    var localCommentsList by remember(comments) { mutableStateOf(comments.orEmpty()) }

    LaunchedEffect(comments) {
        localCommentsList = comments.orEmpty()
    }

    // Collapsed Comment State
    val collapsedIds = remember { mutableStateMapOf<String, Boolean>() }
    // User votes map: commentId -> vote (-1, 0, 1)
    val voteStates = remember { mutableStateMapOf<String, Int>() }

    // Replying target state
    var replyingToComment by remember { mutableStateOf<DiscussionComment?>(null) }
    var editingComment by remember { mutableStateOf<DiscussionComment?>(null) }
    var newCommentText by remember { mutableStateOf("") }
    var composerTag by remember { mutableStateOf<String?>(null) }
    var isSpoilerMode by remember { mutableStateOf(false) }
    var showGifPicker by remember { mutableStateOf(false) }
    var tagPickerExpanded by remember { mutableStateOf(false) }

    BackHandler(enabled = showGifPicker || replyingToComment != null || editingComment != null) {
        when {
            showGifPicker -> showGifPicker = false
            editingComment != null -> {
                editingComment = null
                newCommentText = ""
            }
            replyingToComment != null -> replyingToComment = null
        }
    }

    // Filter comments by selected tag and sort
    val filteredComments = remember(localCommentsList, selectedTag, sortOrder) {
        val byTag = if (selectedTag == "All" || onTagSelect != null) {
            localCommentsList
        } else {
            val tagNumber = selectedTag.replace(Regex("[^0-9]"), "").toIntOrNull()
            val filtered = localCommentsList.filter { comment ->
                val tagStr = comment.tag?.trim()
                val commentTagNum = tagStr?.replace(Regex("[^0-9]"), "")?.toIntOrNull()
                val matchDirect = commentTagNum != null && commentTagNum == tagNumber
                val matchString = tagStr != null && (
                    tagStr.equals(selectedTag, ignoreCase = true) ||
                    tagStr.endsWith(" $tagNumber") ||
                    tagStr == "$tagNumber"
                )
                val matchReply = comment.replies.any { r ->
                    val rNum = r.tag?.replace(Regex("[^0-9]"), "")?.toIntOrNull()
                    rNum == tagNumber || r.tag?.contains("$tagNumber") == true
                }
                matchDirect || matchString || matchReply
            }
            if (filtered.isNotEmpty()) {
                filtered
            } else {
                localCommentsList
            }
        }
        when (sortOrder) {
            CommentSortOrder.NEWEST -> byTag
            CommentSortOrder.OLDEST -> byTag.reversed()
            CommentSortOrder.HIGHEST_RATED -> byTag.sortedByDescending { it.upvotes - it.downvotes }
            CommentSortOrder.LOWEST_RATED -> byTag.sortedBy { it.upvotes - it.downvotes }
        }
    }

    // Flatten tree respecting collapsed states
    val flattenedNodes = remember(filteredComments, collapsedIds.toMap()) {
        flattenCommentTree(filteredComments, collapsedIds)
    }

    fun performSubmitComment() {
        var trimmed = newCommentText.trim()
        if (trimmed.isNotBlank()) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            if (isSpoilerMode && !trimmed.startsWith("||") && !trimmed.startsWith("~!")) {
                trimmed = "~!$trimmed!~"
            }

            val editing = editingComment
            if (editing != null) {
                localCommentsList = updateCommentContentHelper(localCommentsList, editing.id, trimmed)
                onEditComment?.invoke(editing.id, trimmed)
                editingComment = null
                newCommentText = ""
                isSpoilerMode = false
                focusManager.clearFocus()
                return
            }

            val parent = replyingToComment
            val targetTag = composerTag ?: parent?.tag ?: if (selectedTag != "All") selectedTag else "General"

            val effectiveAuthor = currentUsername ?: "You"
            val newComment = DiscussionComment(
                id = "comm_${System.currentTimeMillis()}",
                author = effectiveAuthor,
                authorAvatarUrl = null,
                tag = targetTag,
                content = trimmed,
                timeAgo = "Just now",
                upvotes = 1,
                downvotes = 0,
                parentId = parent?.id
            )

            // Insert into local state
            localCommentsList = if (parent != null) {
                insertNestedReply(localCommentsList, parent.id, newComment)
            } else {
                listOf(newComment) + localCommentsList
            }

            // Dispatch to parent / repository
            onPostComment?.invoke(trimmed, targetTag, parent?.id)

            // Reset compose state
            newCommentText = ""
            replyingToComment = null
            isSpoilerMode = false
            composerTag = null
            focusManager.clearFocus()
        }
    }

    fun submitComment() {
        if (newCommentText.trim().isBlank()) return
        if (!hasAcceptedDantotsuRules) {
            dantotsuRulesChecked = false
            showDantotsuRulesDialog = true
            return
        }
        performSubmitComment()
    }

    if (showDantotsuRulesDialog) {
        DantotsuRulesConsentDialog(
            checked = dantotsuRulesChecked,
            onCheckedChange = { dantotsuRulesChecked = it },
            onDismiss = { showDantotsuRulesDialog = false },
            onConfirm = {
                scope.launch {
                    prefManager.setHasAcceptedDantotsuRules(true)
                    showDantotsuRulesDialog = false
                    performSubmitComment()
                }
            }
        )
    }

    if (showGifPicker) {
        GifPickerSheet(
            onDismiss = { showGifPicker = false },
            onGifSelected = { gifUrl ->
                newCommentText = if (newCommentText.isBlank()) "img($gifUrl)" else "$newCommentText\nimg($gifUrl)"
            }
        )
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Season Selector Rail (if multi-season data is available)
        if (seasons.size > 1) {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 2.dp)
            ) {
                items(seasons, key = { it.seasonNumber }) { s ->
                    val isSelected = s.seasonNumber == selectedSeasonNumber
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (isSelected) AccentArctic else Color.White.copy(alpha = 0.06f))
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                selectedTag = "All"
                                onSeasonSelect?.invoke(s.seasonNumber)
                            }
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = s.name.ifBlank { "Season ${s.seasonNumber}" },
                            color = if (isSelected) Color.Black else Color.White,
                            fontSize = 12.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }
        }

        // Tag Filter Horizontal Rail + Sort Menu Button
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Sort Button with Dropdown
            Box {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color.White.copy(alpha = 0.06f))
                        .clickable { sortMenuExpanded = true }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Sort,
                            contentDescription = "Sort comments",
                            tint = AccentArctic,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = sortOrder.displayName,
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                DropdownMenu(
                    expanded = sortMenuExpanded,
                    onDismissRequest = { sortMenuExpanded = false },
                    modifier = Modifier
                        .background(DarkSurfaceElevated)
                        .border(1.dp, GlassBorder, RoundedCornerShape(8.dp))
                ) {
                    CommentSortOrder.values().forEach { order ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = order.displayName,
                                    color = if (order == sortOrder) AccentArctic else Color.White,
                                    fontWeight = if (order == sortOrder) FontWeight.Bold else FontWeight.Normal,
                                    fontSize = 13.sp
                                )
                            },
                            onClick = {
                                sortOrder = order
                                sortMenuExpanded = false
                                onSortChange?.invoke(order.apiValue)
                            }
                        )
                    }
                }
            }

            // Tag Rail
            LazyRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 2.dp)
            ) {
                items(availableTags, key = { it }) { tag ->
                    val isSelected = tag == selectedTag
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (isSelected) AccentArctic else Color.White.copy(alpha = 0.06f))
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                selectedTag = tag
                                val tagNum = if (tag == "All") null else tag.replace(Regex("[^0-9]"), "").toIntOrNull()
                                onTagSelect?.invoke(tagNum)
                            }
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = tag,
                            color = if (isSelected) AmoledBlack else TextSecondary,
                            fontSize = 12.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }
        }

        // Top-Anchored Comment Composer with Dartotsu Toolbar (Transparent Trakt Style)
        CommentComposerCard(
            editingComment = editingComment,
            replyingToComment = replyingToComment,
            selectedTag = selectedTag,
            newCommentText = newCommentText,
            onNewCommentTextChange = { newCommentText = it },
            onCancelEdit = {
                editingComment = null
                newCommentText = ""
            },
            onCancelReply = { replyingToComment = null },
            composerTag = composerTag,
            onComposerTagSelected = {
                composerTag = it
                tagPickerExpanded = false
            },
            tagPickerExpanded = tagPickerExpanded,
            onTagPickerExpandedChange = { tagPickerExpanded = it },
            availableTags = availableTags,
            isSpoilerMode = isSpoilerMode,
            onToggleSpoilerMode = { isSpoilerMode = !isSpoilerMode },
            onOpenGifPicker = { showGifPicker = true },
            onSubmitComment = ::submitComment
        )

        // Threaded Comments
        if (isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 32.dp),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    color = AccentArctic,
                    modifier = Modifier.size(28.dp),
                    strokeWidth = 2.5.dp
                )
            }
        } else if (flattenedNodes.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val emptyNotice = when {
                        selectedTag != "All" -> "No discussion comments yet for $selectedTag."
                        selectedSeasonNumber > 1 -> "No discussion comments yet for Season $selectedSeasonNumber."
                        else -> "No discussion comments yet."
                    }
                    Text(
                        text = emptyNotice,
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "Be the first to share your thoughts using the box above!",
                        color = Color.White.copy(alpha = 0.80f),
                        fontSize = 12.5.sp
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                flattenedNodes.forEach { node ->
                    val userVote = voteStates[node.comment.id] ?: 0
                    CommentNodeRow(
                        node = node,
                        currentUsername = currentUsername,
                        userVote = userVote,
                        onToggleCollapse = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            val current = collapsedIds[node.comment.id] ?: false
                            collapsedIds[node.comment.id] = !current
                        },
                        onReplyClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            replyingToComment = node.comment
                            editingComment = null
                        },
                        onEditClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            editingComment = node.comment
                            newCommentText = node.comment.content
                            replyingToComment = null
                        },
                        onDeleteClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            localCommentsList = deleteCommentHelper(localCommentsList, node.comment.id)
                            onDeleteComment?.invoke(node.comment.id)
                        },
                        onVote = { voteType ->
                            voteStates[node.comment.id] = voteType
                            onVote?.invoke(node.comment.id, voteType)
                        },
                        onUserClick = { onUserClick?.invoke(node.comment.author, node.comment.anilistUserId) },
                        onLoadReplies = { onLoadReplies?.invoke(node.comment.id) }
                    )
                }
            }
        }
    }
}
