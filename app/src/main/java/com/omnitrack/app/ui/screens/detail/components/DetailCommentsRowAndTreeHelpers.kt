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


@Composable
internal fun CommentNodeRow(
    node: FlattenedCommentNode,
    currentUsername: String?,
    userVote: Int,
    onToggleCollapse: () -> Unit,
    onReplyClick: () -> Unit,
    onEditClick: () -> Unit = {},
    onDeleteClick: () -> Unit = {},
    onVote: (Int) -> Unit,
    onUserClick: () -> Unit,
    onLoadReplies: (() -> Unit)? = null
) {
    val comment = node.comment
    val indentPadding = (node.depth.coerceAtMost(3) * 14).dp
    val clipboardManager = LocalClipboardManager.current
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var menuExpanded by remember { mutableStateOf(false) }

    val isMine = comment.author.equals(currentUsername, ignoreCase = true) || comment.author == "You"

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = indentPadding)
            .height(IntrinsicSize.Min)
    ) {
        // Vertical Thread Guide Line
        if (node.depth > 0) {
            Box(
                modifier = Modifier
                    .width(18.dp)
                    .fillMaxHeight()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onToggleCollapse
                    ),
                contentAlignment = Alignment.CenterStart
            ) {
                Box(
                    modifier = Modifier
                        .width(1.5.dp)
                        .fillMaxHeight()
                        .background(Color.White.copy(alpha = 0.12f))
                )
            }
        }

        // Comment Content Container
        Column(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(8.dp)),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Header: [-]/[+] + Avatar + Author + Tag + Time + 3-Dots Menu
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    // Collapse Toggle Icon
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.06f))
                            .clickable(onClick = onToggleCollapse),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (node.isCollapsed) Icons.Default.Add else Icons.Default.Remove,
                            contentDescription = if (node.isCollapsed) "Expand" else "Collapse",
                            tint = TextSecondary,
                            modifier = Modifier.size(12.dp)
                        )
                    }

                    // User Avatar
                    if (!comment.authorAvatarUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = comment.authorAvatarUrl,
                            contentDescription = comment.author,
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .clickable(onClick = onUserClick),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.10f))
                            .clickable(onClick = onUserClick),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = comment.author.take(1).uppercase(),
                                color = AccentArctic,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    // Username
                    Text(
                        text = comment.author,
                        color = TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clickable(onClick = onUserClick)
                    )

                    // Optional Tag
                    if (!comment.tag.isNullOrBlank()) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(AccentArctic.copy(alpha = 0.15f))
                                .padding(horizontal = 6.dp, vertical = 1.dp)
                        ) {
                            Text(
                                text = comment.tag,
                                color = AccentArctic,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    // Relative Timestamp
                    Text(
                        text = "• ${comment.timeAgo}",
                        color = Color.White.copy(alpha = 0.80f),
                        fontSize = 11.5.sp
                    )

                    // If collapsed, show hidden count
                    if (node.isCollapsed && node.totalChildReplies > 0) {
                        Text(
                            text = "• ${node.totalChildReplies} replies hidden",
                            color = Color.White.copy(alpha = 0.85f),
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                // 3-Dots Menu Button (Dartotsu Style)
                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier.size(24.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "Options",
                            tint = Color.White.copy(alpha = 0.60f),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                        modifier = Modifier
                            .background(DarkSurfaceElevated)
                            .border(1.dp, GlassBorder, RoundedCornerShape(8.dp))
                    ) {
                        DropdownMenuItem(
                            text = { Text("Copy Text", color = Color.White, fontSize = 13.sp) },
                            onClick = {
                                menuExpanded = false
                                clipboardManager.setText(AnnotatedString(comment.content))
                                Toast.makeText(context, "Comment copied to clipboard", Toast.LENGTH_SHORT).show()
                            },
                            leadingIcon = {
                                Icon(Icons.Default.ContentCopy, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                            }
                        )
                        if (isMine) {
                            DropdownMenuItem(
                                text = { Text("Edit", color = Color.White, fontSize = 13.sp) },
                                onClick = {
                                    menuExpanded = false
                                    onEditClick()
                                },
                                leadingIcon = {
                                    Icon(Icons.Default.Edit, contentDescription = null, tint = AccentArctic, modifier = Modifier.size(16.dp))
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Delete", color = Color(0xFFE53935), fontSize = 13.sp) },
                                onClick = {
                                    menuExpanded = false
                                    onDeleteClick()
                                },
                                leadingIcon = {
                                    Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = Color(0xFFE53935), modifier = Modifier.size(16.dp))
                                }
                            )
                        } else {
                            DropdownMenuItem(
                                text = { Text("Report", color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp) },
                                onClick = {
                                    menuExpanded = false
                                    Toast.makeText(context, "Comment reported", Toast.LENGTH_SHORT).show()
                                },
                                leadingIcon = {
                                    Icon(Icons.Default.Flag, contentDescription = null, tint = Color.White.copy(alpha = 0.8f), modifier = Modifier.size(16.dp))
                                }
                            )
                        }
                    }
                }
            }

            // Body & Action Bar (Hidden when collapsed)
            if (!node.isCollapsed) {
                // Comment Body: Rich formatting + long-press to copy
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 28.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onToggleCollapse
                        )
                ) {
                    CommentRichContent(
                        content = comment.content
                    )
                }

                // Actions: Dartotsu Like/Dislike Capsule + Reply Pill
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 28.dp, top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val netScore = (comment.upvotes - comment.downvotes) + userVote
                    DartotsuLikeDislikeCapsule(
                        score = netScore,
                        userVote = userVote,
                        onVote = { vote ->
                            onVote(vote)
                        }
                    )

                    // Reply Action Pill
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.05f))
                            .clickable(onClick = onReplyClick)
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Reply,
                            contentDescription = "Reply",
                            tint = Color.White.copy(alpha = 0.85f),
                            modifier = Modifier.size(11.dp)
                        )
                        Text(
                            text = "Reply",
                            color = Color.White.copy(alpha = 0.85f),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    if (comment.replies.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.03f))
                                .clickable(onClick = onToggleCollapse)
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.ChatBubbleOutline,
                                contentDescription = "Replies",
                                tint = Color.White.copy(alpha = 0.75f),
                                modifier = Modifier.size(11.dp)
                            )
                            Text(
                                text = "${comment.replies.size}",
                                color = Color.White.copy(alpha = 0.75f),
                                fontSize = 11.sp
                            )
                        }
                    } else if (comment.replyCount > 0) {
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(AccentArctic.copy(alpha = 0.12f))
                                .clickable { onLoadReplies?.invoke() }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.ChatBubbleOutline,
                                contentDescription = "View replies",
                                tint = AccentArctic,
                                modifier = Modifier.size(11.dp)
                            )
                            Text(
                                text = "${comment.replyCount} ${if (comment.replyCount == 1) "reply" else "replies"}",
                                color = AccentArctic,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 1:1 Dartotsu Like / Dislike Rounded Capsule:
 * Thumbs Up (blue when active), Score in center, Thumbs Down (red when active).
 */
@Composable
fun DartotsuLikeDislikeCapsule(
    score: Int,
    userVote: Int, // 1 for liked, -1 for disliked, 0 for neutral
    onVote: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val isLiked = userVote == 1
    val isDisliked = userVote == -1

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(Color.White.copy(alpha = 0.05f))
            .padding(horizontal = 6.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        // Thumbs Up
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .clickable { onVote(if (isLiked) 0 else 1) }
                .padding(3.dp),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.ThumbUp,
                contentDescription = "Like",
                tint = if (isLiked) AccentArctic else Color.White.copy(alpha = 0.60f),
                modifier = Modifier.size(13.dp)
            )
        }

        // Score
        Text(
            text = "$score",
            color = when {
                isLiked -> AccentArctic
                isDisliked -> Color(0xFFE53935)
                else -> Color.White.copy(alpha = 0.85f)
            },
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold
        )

        // Thumbs Down
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .clickable { onVote(if (isDisliked) 0 else -1) }
                .padding(3.dp),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.ThumbDown,
                contentDescription = "Dislike",
                tint = if (isDisliked) Color(0xFFE53935) else Color.White.copy(alpha = 0.60f),
                modifier = Modifier.size(13.dp)
            )
        }
    }
}

/**
 * Flattens tree into linear list for safe non-nested vertical rendering.
 */
internal fun flattenCommentTree(
    comments: List<DiscussionComment>,
    collapsedMap: Map<String, Boolean>,
    currentDepth: Int = 0
): List<FlattenedCommentNode> {
    val result = mutableListOf<FlattenedCommentNode>()
    for (comment in comments) {
        val isCollapsed = collapsedMap[comment.id] ?: false
        val totalChildren = countAllDescendants(comment)
        result.add(
            FlattenedCommentNode(
                comment = comment,
                depth = currentDepth,
                isCollapsed = isCollapsed,
                totalChildReplies = totalChildren
            )
        )
        if (!isCollapsed && comment.replies.isNotEmpty()) {
            result.addAll(flattenCommentTree(comment.replies, collapsedMap, currentDepth + 1))
        }
    }
    return result
}

/**
 * Counts total nested replies under a given comment node.
 */
internal fun countAllDescendants(comment: DiscussionComment): Int {
    if (comment.replies.isEmpty()) return comment.replyCount
    var count = comment.replies.size
    for (reply in comment.replies) {
        count += countAllDescendants(reply)
    }
    return count
}

internal fun insertNestedReply(
    list: List<DiscussionComment>,
    parentId: String,
    newReply: DiscussionComment
): List<DiscussionComment> {
    return list.map { item ->
        if (item.id == parentId) {
            item.copy(replies = item.replies + newReply.copy(depth = item.depth + 1))
        } else if (item.replies.isNotEmpty()) {
            item.copy(replies = insertNestedReply(item.replies, parentId, newReply))
        } else {
            item
        }
    }
}

internal fun updateCommentContentHelper(
    list: List<DiscussionComment>,
    targetId: String,
    newContent: String
): List<DiscussionComment> {
    return list.map { item ->
        if (item.id == targetId) {
            item.copy(content = newContent)
        } else if (item.replies.isNotEmpty()) {
            item.copy(replies = updateCommentContentHelper(item.replies, targetId, newContent))
        } else {
            item
        }
    }
}

internal fun deleteCommentHelper(
    list: List<DiscussionComment>,
    targetId: String
): List<DiscussionComment> {
    return list.filter { it.id != targetId }.map { item ->
        if (item.replies.isNotEmpty()) {
            item.copy(replies = deleteCommentHelper(item.replies, targetId))
        } else {
            item
        }
    }
}

/**
 * High-quality seed discussion thread tree across multiple episodes.
 */
internal fun createSampleDiscussionComments(mediaType: MediaType, totalEpisodes: Int = 24): List<DiscussionComment> {
    val isReading = mediaType == MediaType.MANGA || mediaType == MediaType.NOVEL
    val prefix = if (isReading) "Ch" else "Ep"
    val list = mutableListOf<DiscussionComment>()

    list.add(
        DiscussionComment(
            id = "comm_1",
            author = "KusuriyaFan",
            authorAvatarUrl = "https://s4.anilist.co/file/anilistcdn/user/avatar/large/default.png",
            anilistUserId = 5124,
            tag = "$prefix 1",
            content = "The animation direction and sound design in this first entry were phenomenal! The mystery hook is already so compelling.",
            timeAgo = "2h ago",
            upvotes = 342,
            downvotes = 8,
            replies = listOf(
                DiscussionComment(
                    id = "comm_1_1",
                    author = "AoiSeiyuu",
                    authorAvatarUrl = null,
                    tag = "$prefix 1",
                    content = "Aoi Yuuki's voice acting fits Maomao's sarcastic inner monologues to absolute perfection.",
                    timeAgo = "1h ago",
                    upvotes = 129,
                    downvotes = 2,
                    depth = 1,
                    replies = listOf(
                        DiscussionComment(
                            id = "comm_1_1_1",
                            author = "LightNovelReader",
                            authorAvatarUrl = null,
                            tag = "$prefix 1",
                            content = "100% agreed! Having read the novel, she brings out the exact dry humor the author wrote.",
                            timeAgo = "45m ago",
                            upvotes = 48,
                            downvotes = 0,
                            depth = 2
                        )
                    )
                ),
                DiscussionComment(
                    id = "comm_1_2",
                    author = "Cinephile_99",
                    authorAvatarUrl = null,
                    tag = "$prefix 1",
                    content = "The visual fidelity on AMOLED 1440p looks insane. Loving the color grading in the inner palace scenes.",
                    timeAgo = "30m ago",
                    upvotes = 74,
                    downvotes = 1,
                    depth = 1
                )
            )
        )
    )

    list.add(
        DiscussionComment(
            id = "comm_2",
            author = "JinshiEnjoyer",
            authorAvatarUrl = null,
            tag = "$prefix 2",
            content = "Jinshi's expressions whenever Maomao completely ignores his celestial charm never fail to make me burst out laughing.",
            timeAgo = "4h ago",
            upvotes = 215,
            downvotes = 4,
            replies = listOf(
                DiscussionComment(
                    id = "comm_2_1",
                    author = "ImperialCourtPhysician",
                    authorAvatarUrl = null,
                    tag = "$prefix 2",
                    content = "She is literally only interested in poisonous herbs and ox bezoars. Best protagonist of the season.",
                    timeAgo = "3h ago",
                    upvotes = 93,
                    downvotes = 1,
                    depth = 1
                )
            )
        )
    )

    list.add(
        DiscussionComment(
            id = "comm_gen",
            author = "OmniAnimeClub",
            authorAvatarUrl = null,
            tag = "General",
            content = "For anyone wondering about reading ahead, the light novel expands heavily on the medical deductions and imperial politics. Both adaptation and source are masterpieces!",
            timeAgo = "6h ago",
            upvotes = 512,
            downvotes = 11
        )
    )

    return list
}
