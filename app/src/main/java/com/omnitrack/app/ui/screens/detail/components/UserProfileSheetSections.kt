package com.omnitrack.app.ui.screens.detail.components

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Mail
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.omnitrack.app.data.model.UserProfileData
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.SurfaceCard

@Composable
internal fun UserProfileHeaderBanner(
    profile: UserProfileData,
    onOpenPhoto: (String, String) -> Unit
) {
    val context = LocalContext.current
    Box(modifier = Modifier.fillMaxWidth().height(130.dp)) {
        if (!profile.bannerUrl.isNullOrBlank()) {
            AsyncImage(
                model = ImageRequest.Builder(context).data(profile.bannerUrl).crossfade(true).build(),
                contentDescription = "${profile.username} banner",
                modifier = Modifier.fillMaxWidth().clickable { profile.bannerUrl?.let { onOpenPhoto(it, profile.username) } },
                contentScale = ContentScale.Crop
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.linearGradient(listOf(AccentGold.copy(alpha = 0.35f), AmoledBlack)))
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp)
                .align(Alignment.BottomCenter)
                .background(Brush.verticalGradient(listOf(Color.Transparent, AmoledBlack)))
        )
    }
}

@Composable
internal fun UserProfileIdentityAndActionsRow(
    profile: UserProfileData,
    isSelf: Boolean,
    isFollowing: Boolean,
    isSendingFollow: Boolean,
    showOverflowMenu: Boolean,
    clipboard: ClipboardManager,
    onOpenPhoto: (String, String) -> Unit,
    onToggleFollow: () -> Unit,
    onToggleMessageInput: () -> Unit,
    onShowOverflowMenuChange: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(top = 4.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            modifier = Modifier
                .size(76.dp)
                .clip(CircleShape)
                .background(SurfaceCard)
                .border(2.dp, AccentGold, CircleShape)
                .clickable(enabled = !profile.avatarUrl.isNullOrBlank()) { profile.avatarUrl?.let { onOpenPhoto(it, profile.username) } }
        ) {
            if (!profile.avatarUrl.isNullOrBlank()) {
                AsyncImage(
                    model = ImageRequest.Builder(context).data(profile.avatarUrl).crossfade(true).build(),
                    contentDescription = profile.username,
                    modifier = Modifier.fillMaxWidth(),
                    contentScale = ContentScale.Crop
                )
            }
        }

        Column(modifier = Modifier.weight(1f).padding(bottom = 2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(text = profile.username, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            Text(text = "@${profile.username} • #${profile.userId}", color = Color.White.copy(alpha = 0.80f), fontSize = 12.sp)
        }

        if (isSelf) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color.White.copy(alpha = 0.08f))
                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(999.dp))
                    .padding(horizontal = 14.dp, vertical = 7.dp)
            ) {
                Text(text = "Your Profile", color = AccentGold, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        } else {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (isFollowing) Color.White.copy(alpha = 0.12f) else AccentGold)
                    .border(1.dp, if (isFollowing) Color.White.copy(alpha = 0.14f) else AccentGold, RoundedCornerShape(999.dp))
                    .clickable(enabled = !isSendingFollow) {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onToggleFollow()
                    }
                    .padding(horizontal = 14.dp, vertical = 7.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(
                        imageVector = if (isFollowing) Icons.Default.Check else Icons.Default.PersonAdd,
                        contentDescription = null,
                        tint = if (isFollowing) Color.White else AmoledBlack,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = if (isFollowing) "Following" else "Follow",
                        color = if (isFollowing) Color.White else AmoledBlack,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.08f))
                    .border(1.dp, Color.White.copy(alpha = 0.14f), CircleShape)
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onToggleMessageInput()
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(imageVector = Icons.Default.Mail, contentDescription = "Message", tint = Color.White, modifier = Modifier.size(15.dp))
            }
        }

        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.08f))
                .border(1.dp, Color.White.copy(alpha = 0.14f), CircleShape)
                .clickable { onShowOverflowMenuChange(true) },
            contentAlignment = Alignment.Center
        ) {
            Icon(imageVector = Icons.Default.MoreVert, contentDescription = "Options", tint = Color.White, modifier = Modifier.size(16.dp))
            DropdownMenu(
                expanded = showOverflowMenu,
                onDismissRequest = { onShowOverflowMenuChange(false) },
                modifier = Modifier.background(AmoledBlack).border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(12.dp))
            ) {
                if (!isSelf) {
                    DropdownMenuItem(
                        text = { Text(if (isFollowing) "Unsubscribe / Unfollow" else "Subscribe / Follow", color = Color.White, fontSize = 13.sp) },
                        leadingIcon = { Icon(Icons.Default.PersonAdd, contentDescription = null, tint = AccentGold, modifier = Modifier.size(16.dp)) },
                        onClick = {
                            onShowOverflowMenuChange(false)
                            onToggleFollow()
                        }
                    )
                }
                DropdownMenuItem(
                    text = { Text("Share Profile", color = Color.White, fontSize = 13.sp) },
                    leadingIcon = { Icon(Icons.Default.Share, contentDescription = null, tint = AccentGold, modifier = Modifier.size(16.dp)) },
                    onClick = {
                        onShowOverflowMenuChange(false)
                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                            putExtra(Intent.EXTRA_TEXT, "https://anilist.co/user/${profile.username}")
                            type = "text/plain"
                        }
                        context.startActivity(Intent.createChooser(sendIntent, "Share ${profile.username}'s Profile"))
                    }
                )
                DropdownMenuItem(
                    text = { Text("Share Card", color = Color.White, fontSize = 13.sp) },
                    leadingIcon = { Icon(Icons.Default.Star, contentDescription = null, tint = AccentGold, modifier = Modifier.size(16.dp)) },
                    onClick = {
                        onShowOverflowMenuChange(false)
                        val cardText = "${profile.username}'s Anime Stats:\nAnime: ${profile.animeCount} • Episodes: ${profile.episodesWatched} • Score: ${if (profile.animeMeanScore > 0) "${profile.animeMeanScore.toInt()}%" else "—"}\nManga: ${profile.mangaCount} • Chapters: ${profile.chaptersRead}\nhttps://anilist.co/user/${profile.username}"
                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                            putExtra(Intent.EXTRA_TEXT, cardText)
                            type = "text/plain"
                        }
                        context.startActivity(Intent.createChooser(sendIntent, "Share Card"))
                    }
                )
                DropdownMenuItem(
                    text = { Text("Open in Browser", color = Color.White, fontSize = 13.sp) },
                    leadingIcon = { Icon(Icons.Default.OpenInBrowser, contentDescription = null, tint = AccentGold, modifier = Modifier.size(16.dp)) },
                    onClick = {
                        onShowOverflowMenuChange(false)
                        try {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://anilist.co/user/${profile.username}")))
                        } catch (_: Exception) {}
                    }
                )
                DropdownMenuItem(
                    text = { Text("Copy Link", color = Color.White, fontSize = 13.sp) },
                    leadingIcon = { Icon(Icons.Default.ContentCopy, contentDescription = null, tint = AccentGold, modifier = Modifier.size(16.dp)) },
                    onClick = {
                        onShowOverflowMenuChange(false)
                        clipboard.setText(AnnotatedString("https://anilist.co/user/${profile.username}"))
                        Toast.makeText(context, "Link copied to clipboard", Toast.LENGTH_SHORT).show()
                    }
                )
                DropdownMenuItem(
                    text = { Text("Copy User ID", color = Color.White, fontSize = 13.sp) },
                    leadingIcon = { Icon(Icons.Default.ContentCopy, contentDescription = null, tint = AccentGold, modifier = Modifier.size(16.dp)) },
                    onClick = {
                        onShowOverflowMenuChange(false)
                        clipboard.setText(AnnotatedString("${profile.userId}"))
                        Toast.makeText(context, "User ID #${profile.userId} copied", Toast.LENGTH_SHORT).show()
                    }
                )
            }
        }
    }
}

@Composable
internal fun UserProfileDirectMessageComposer(
    username: String,
    messageText: String,
    isSendingMessage: Boolean,
    onMessageTextChange: (String) -> Unit,
    onSendMessage: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 10.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(Color.White.copy(alpha = 0.06f))
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(999.dp))
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        BasicTextField(
            value = messageText,
            onValueChange = onMessageTextChange,
            textStyle = TextStyle(color = Color.White, fontSize = 13.sp),
            cursorBrush = SolidColor(AccentGold),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { if (messageText.isNotBlank()) onSendMessage() }),
            modifier = Modifier.weight(1f),
            decorationBox = { innerTextField ->
                if (messageText.isEmpty()) {
                    Text(text = "Send private message to @$username...", color = Color.White.copy(alpha = 0.5f), fontSize = 13.sp)
                }
                innerTextField()
            }
        )
        if (messageText.isNotBlank()) {
            Box(
                modifier = Modifier.clip(CircleShape).clickable(enabled = !isSendingMessage, onClick = onSendMessage).padding(4.dp)
            ) {
                Icon(imageVector = Icons.AutoMirrored.Filled.Send, contentDescription = "Send", tint = AccentGold, modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
internal fun UserProfileListButtonsAndTabs(
    animeCount: Int,
    mangaCount: Int,
    activityCount: Int,
    selectedTab: Int,
    onBrowseAnime: () -> Unit,
    onBrowseManga: () -> Unit,
    onSelectTab: (Int) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(10.dp))
                .background(Color.White.copy(alpha = 0.05f))
                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
                .clickable(onClick = onBrowseAnime)
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center, modifier = Modifier.fillMaxWidth()) {
                Text(text = "Anime List ($animeCount)", color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(10.dp))
                .background(Color.White.copy(alpha = 0.05f))
                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
                .clickable(onClick = onBrowseManga)
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center, modifier = Modifier.fillMaxWidth()) {
                Text(text = "Manga List ($mangaCount)", color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(22.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "Overview",
            color = if (selectedTab == 0) Color.White else Color.White.copy(alpha = 0.50f),
            fontSize = 17.sp,
            fontWeight = if (selectedTab == 0) FontWeight.Bold else FontWeight.SemiBold,
            modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onSelectTab(0)
            }
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onSelectTab(1)
            }
        ) {
            Text(
                text = "Feed",
                color = if (selectedTab == 1) Color.White else Color.White.copy(alpha = 0.50f),
                fontSize = 17.sp,
                fontWeight = if (selectedTab == 1) FontWeight.Bold else FontWeight.SemiBold
            )
            if (activityCount > 0) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (selectedTab == 1) AccentGold.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.10f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "$activityCount",
                        color = if (selectedTab == 1) AccentGold else Color.White.copy(alpha = 0.70f),
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
        Text(
            text = "Scores & Stats",
            color = if (selectedTab == 2) Color.White else Color.White.copy(alpha = 0.50f),
            fontSize = 17.sp,
            fontWeight = if (selectedTab == 2) FontWeight.Bold else FontWeight.SemiBold,
            modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onSelectTab(2)
            }
        )
    }
}
