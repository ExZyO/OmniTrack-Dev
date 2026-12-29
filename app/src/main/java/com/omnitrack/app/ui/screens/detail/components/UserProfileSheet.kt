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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.ImageBitmap
import com.omnitrack.app.data.preferences.FallbackBackgroundStyle
import com.omnitrack.app.data.preferences.PresentationSettings
import com.omnitrack.app.ui.components.ArtworkBackdrop
import com.omnitrack.app.ui.components.CoverGlowBox
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.SheetState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.omnitrack.app.data.enrichment.EnrichmentRepository
import com.omnitrack.app.data.model.AnimeCharacterItem
import com.omnitrack.app.data.model.AnimeStaffItem
import com.omnitrack.app.data.model.UserProfileData
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.SurfaceCard
import kotlinx.coroutines.launch

/**
 * 1:1 Dartotsu-grade User Profile, Feed & Social Analytics Sheet:
 * - 100% Unboxed Pure AMOLED Black `#000000` design.
 * - Social Actions: Subscribe/Follow, Share Profile, Share Card, Open in Browser, Copy Link, Copy User ID.
 * - Unboxed Activity Feed with chips filter: All, Anime, Manga, Messages.
 * - Full Media List Viewer: Clickable Anime/Manga counts open browsable list with Status filter, search, sort, and Random Entry picker!
 * - Activity Heatmap: 52-week calendar grid across months showing contributions.
 * - Deep Analytics & Scores: Anime / Manga toggle, Metric Switcher (Count, Time, Mean Score), and 12 breakdown charts:
 *   Scores, Formats, Statuses, Lengths, Release Years, Start Years, Genres, Tags, Countries, Voice Actors, Staff, Studios.
 * - Rich formatting for user bio and comments via CommentRichContent.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun UserProfileSheet(
    username: String?,
    anilistUserId: Int?,
    userAuthToken: String? = null,
    currentUsername: String? = null,
    presentationSettings: PresentationSettings? = null,
    backdropBitmap: ImageBitmap? = null,
    backdropTargetUrl: String? = null,
    onOpenMediaPreview: ((RecommendationItem) -> Unit)? = null,
    onOpenCharacter: ((AnimeCharacterItem) -> Unit)? = null,
    onOpenStaff: ((AnimeStaffItem) -> Unit)? = null,
    onOpenMediaList: ((userId: Int, username: String, isAnime: Boolean) -> Unit)? = null,
    enrichmentRepository: EnrichmentRepository = remember { EnrichmentRepository() },
    onDismiss: () -> Unit,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
) {
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var profile by remember { mutableStateOf<UserProfileData?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var isFollowing by remember { mutableStateOf(false) }
    var isSendingFollow by remember { mutableStateOf(false) }
    var selectedTab by remember { mutableIntStateOf(0) } // 0: Overview, 1: Feed, 2: Scores & Stats

    var showMessageInput by remember { mutableStateOf(false) }
    var messageText by remember { mutableStateOf("") }
    var isSendingMessage by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var photoViewer by remember { mutableStateOf<Pair<String, String>?>(null) }

    // Fallback inline state if onOpenMediaList is not provided
    var browsingMediaListType by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val profileScrollState = rememberScrollState()
    val mediaListState = rememberSaveable(browsingMediaListType, saver = LazyListState.Saver) {
        LazyListState()
    }

    // Feed Filter State: "ALL", "ANIME", "MANGA", "TEXT"
    var feedFilter by remember { mutableStateOf("ALL") }

    // Analytics Media Toggle: true = Anime, false = Manga
    var analyticsIsAnime by remember { mutableStateOf(true) }
    // Analytics Metric: 0 = Count, 1 = Time (Hours/Chapters), 2 = Mean Score
    var analyticsMetric by remember { mutableIntStateOf(0) }

    val isSelf = remember(username, profile?.username, currentUsername) {
        val target = profile?.username ?: username
        !target.isNullOrBlank() && !currentUsername.isNullOrBlank() &&
            target.equals(currentUsername, ignoreCase = true)
    }

    LaunchedEffect(username, anilistUserId) {
        isLoading = true
        val data = enrichmentRepository.fetchAniListUserProfile(
            username = username,
            userId = anilistUserId,
            userAuthToken = userAuthToken
        )
        profile = data
        if (data != null) {
            isFollowing = data.isFollowing
        }
        isLoading = false
    }

    photoViewer?.let { (url, name) -> ProfilePhotoViewer(imageUrl = url, title = name, onDismiss = { photoViewer = null }) }
    InWindowBottomSheet(
        onDismiss = {
            when {
                photoViewer != null -> photoViewer = null
                browsingMediaListType != null -> browsingMediaListType = null
                else -> onDismiss()
            }
        },
        isAtTop = {
            if (browsingMediaListType != null) {
                mediaListState.firstVisibleItemIndex == 0 && mediaListState.firstVisibleItemScrollOffset == 0
            } else {
                profileScrollState.value == 0
            }
        },
        showDragHandle = false,
        maxHeightFraction = 0.92f
    ) {
        Box(
            modifier = Modifier.fillMaxSize()
        ) {
            // Background presentation matching detail page
            when (presentationSettings?.fallbackBackgroundStyle) {
                FallbackBackgroundStyle.CINEMATIC_BLUR -> {
                    ArtworkBackdrop(
                        image = backdropBitmap,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)))
                }
                FallbackBackgroundStyle.DOMINANT_COLOR -> {
                    CoverGlowBox(
                        imageUrl = backdropTargetUrl,
                        modifier = Modifier.fillMaxSize()
                    ) {}
                    Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)))
                }
                else -> {
                    Box(modifier = Modifier.fillMaxSize().background(AmoledBlack))
                }
            }

            Box(modifier = Modifier.fillMaxSize()) {
        val p = profile
        if (isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(340.dp),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(36.dp),
                    color = AccentGold,
                    strokeWidth = 3.dp
                )
            }
        } else if (p == null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(280.dp)
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "User Profile Unavailable",
                        color = Color.White,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Could not resolve an AniList user profile for $username.",
                        color = Color.White.copy(alpha = 0.70f),
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else if (browsingMediaListType != null) {
            // Fallback inline browsable list if no stack callback was provided
            UserMediaListSheetView(
                userId = p.userId,
                username = p.username,
                isAnime = browsingMediaListType == true,
                enrichmentRepository = enrichmentRepository,
                listState = mediaListState,
                onBack = { browsingMediaListType = null },
                onOpenMediaPreview = onOpenMediaPreview
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(profileScrollState)
            ) {
                // Header Banner
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(130.dp)
                ) {
                    if (!p.bannerUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = ImageRequest.Builder(context)
                                .data(p.bannerUrl)
                                .crossfade(true)
                                .build(),
                            contentDescription = "${p.username} banner",
                            modifier = Modifier.fillMaxWidth().clickable { p.bannerUrl?.let { photoViewer = it to p.username } },
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    Brush.linearGradient(
                                        listOf(AccentGold.copy(alpha = 0.35f), AmoledBlack)
                                    )
                                )
                        )
                    }

                    // Scrim gradient
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(60.dp)
                            .align(Alignment.BottomCenter)
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color.Transparent, AmoledBlack)
                                )
                            )
                    )
                }

                // Avatar, Info, Social Menu & Follow Button Row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .padding(top = 4.dp),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Avatar
                    Box(
                        modifier = Modifier
                            .size(76.dp)
                            .clip(CircleShape)
                            .background(SurfaceCard)
                            .border(2.dp, AccentGold, CircleShape)
                            .clickable(enabled = !p.avatarUrl.isNullOrBlank()) { p.avatarUrl?.let { photoViewer = it to p.username } }
                    ) {
                        if (!p.avatarUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = ImageRequest.Builder(context)
                                    .data(p.avatarUrl)
                                    .crossfade(true)
                                    .build(),
                                contentDescription = p.username,
                                modifier = Modifier.fillMaxWidth(),
                                contentScale = ContentScale.Crop
                            )
                        }
                    }

                    // Name, Handle & Actions
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(bottom = 2.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = p.username,
                            color = Color.White,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "@${p.username} • #${p.userId}",
                            color = Color.White.copy(alpha = 0.80f),
                            fontSize = 12.sp
                        )
                    }

                    if (isSelf) {
                        // User's own profile badge
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(Color.White.copy(alpha = 0.08f))
                                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(999.dp))
                                .padding(horizontal = 14.dp, vertical = 7.dp)
                        ) {
                            Text(
                                text = "Your Profile",
                                color = AccentGold,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    } else {
                        // Follow Button
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (isFollowing) Color.White.copy(alpha = 0.12f) else AccentGold)
                                .border(
                                    1.dp,
                                    if (isFollowing) Color.White.copy(alpha = 0.14f) else AccentGold,
                                    RoundedCornerShape(999.dp)
                                )
                                .clickable(enabled = !isSendingFollow) {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    if (userAuthToken.isNullOrBlank()) {
                                        Toast.makeText(context, "Log in with AniList in Settings to follow users", Toast.LENGTH_SHORT).show()
                                        return@clickable
                                    }
                                    scope.launch {
                                        isSendingFollow = true
                                        val success = enrichmentRepository.toggleFollowUser(p.userId, userAuthToken)
                                        if (success) {
                                            isFollowing = !isFollowing
                                        }
                                        isSendingFollow = false
                                    }
                                }
                                .padding(horizontal = 14.dp, vertical = 7.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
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

                        // Message Action Button
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.08f))
                                .border(1.dp, Color.White.copy(alpha = 0.14f), CircleShape)
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    showMessageInput = !showMessageInput
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Mail,
                                contentDescription = "Message",
                                tint = Color.White,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }

                    // 3-Dots Social Overflow Menu (Subscribe, Share Profile, Share Card, Browser, Copy Link/ID)
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.08f))
                            .border(1.dp, Color.White.copy(alpha = 0.14f), CircleShape)
                            .clickable { showOverflowMenu = true },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "Options",
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                        DropdownMenu(
                            expanded = showOverflowMenu,
                            onDismissRequest = { showOverflowMenu = false },
                            modifier = Modifier
                                .background(AmoledBlack)
                                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(12.dp))
                        ) {
                            if (!isSelf) {
                                DropdownMenuItem(
                                    text = { Text(if (isFollowing) "Unsubscribe / Unfollow" else "Subscribe / Follow", color = Color.White, fontSize = 13.sp) },
                                    leadingIcon = { Icon(Icons.Default.PersonAdd, contentDescription = null, tint = AccentGold, modifier = Modifier.size(16.dp)) },
                                    onClick = {
                                        showOverflowMenu = false
                                        if (userAuthToken.isNullOrBlank()) {
                                            Toast.makeText(context, "Log in with AniList in Settings to follow", Toast.LENGTH_SHORT).show()
                                        } else {
                                            scope.launch {
                                                isSendingFollow = true
                                                val success = enrichmentRepository.toggleFollowUser(p.userId, userAuthToken)
                                                if (success) isFollowing = !isFollowing
                                                isSendingFollow = false
                                            }
                                        }
                                    }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("Share Profile", color = Color.White, fontSize = 13.sp) },
                                leadingIcon = { Icon(Icons.Default.Share, contentDescription = null, tint = AccentGold, modifier = Modifier.size(16.dp)) },
                                onClick = {
                                    showOverflowMenu = false
                                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                        putExtra(Intent.EXTRA_TEXT, "https://anilist.co/user/${p.username}")
                                        type = "text/plain"
                                    }
                                    context.startActivity(Intent.createChooser(sendIntent, "Share ${p.username}'s Profile"))
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Share Card", color = Color.White, fontSize = 13.sp) },
                                leadingIcon = { Icon(Icons.Default.Star, contentDescription = null, tint = AccentGold, modifier = Modifier.size(16.dp)) },
                                onClick = {
                                    showOverflowMenu = false
                                    val cardText = "${p.username}'s Anime Stats:\nAnime: ${p.animeCount} • Episodes: ${p.episodesWatched} • Score: ${if (p.animeMeanScore > 0) "${p.animeMeanScore.toInt()}%" else "—"}\nManga: ${p.mangaCount} • Chapters: ${p.chaptersRead}\nhttps://anilist.co/user/${p.username}"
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
                                    showOverflowMenu = false
                                    try {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://anilist.co/user/${p.username}")))
                                    } catch (_: Exception) {}
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Copy Link", color = Color.White, fontSize = 13.sp) },
                                leadingIcon = { Icon(Icons.Default.ContentCopy, contentDescription = null, tint = AccentGold, modifier = Modifier.size(16.dp)) },
                                onClick = {
                                    showOverflowMenu = false
                                    clipboard.setText(AnnotatedString("https://anilist.co/user/${p.username}"))
                                    Toast.makeText(context, "Link copied to clipboard", Toast.LENGTH_SHORT).show()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Copy User ID", color = Color.White, fontSize = 13.sp) },
                                leadingIcon = { Icon(Icons.Default.ContentCopy, contentDescription = null, tint = AccentGold, modifier = Modifier.size(16.dp)) },
                                onClick = {
                                    showOverflowMenu = false
                                    clipboard.setText(AnnotatedString("${p.userId}"))
                                    Toast.makeText(context, "User ID #${p.userId} copied", Toast.LENGTH_SHORT).show()
                                }
                            )
                        }
                    }
                }

                // Direct Message Inline Composer
                if (showMessageInput && !isSelf) {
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
                            onValueChange = { messageText = it },
                            textStyle = TextStyle(color = Color.White, fontSize = 13.sp),
                            cursorBrush = SolidColor(AccentGold),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = {
                                if (messageText.isNotBlank()) {
                                    if (userAuthToken.isNullOrBlank()) {
                                        Toast.makeText(context, "Log in with AniList in Settings to send DMs", Toast.LENGTH_SHORT).show()
                                        return@KeyboardActions
                                    }
                                    scope.launch {
                                        isSendingMessage = true
                                        val ok = enrichmentRepository.sendDirectMessage(p.userId, messageText.trim(), userAuthToken)
                                        isSendingMessage = false
                                        if (ok) {
                                            Toast.makeText(context, "Message sent to @${p.username}!", Toast.LENGTH_SHORT).show()
                                            messageText = ""
                                            showMessageInput = false
                                        } else {
                                            Toast.makeText(context, "Failed to send message", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                }
                            }),
                            modifier = Modifier.weight(1f),
                            decorationBox = { innerTextField ->
                                if (messageText.isEmpty()) {
                                    Text(
                                        text = "Send private message to @${p.username}...",
                                        color = Color.White.copy(alpha = 0.5f),
                                        fontSize = 13.sp
                                    )
                                }
                                innerTextField()
                            }
                        )

                        if (messageText.isNotBlank()) {
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable(enabled = !isSendingMessage) {
                                        if (userAuthToken.isNullOrBlank()) {
                                            Toast.makeText(context, "Log in with AniList in Settings to send DMs", Toast.LENGTH_SHORT).show()
                                            return@clickable
                                        }
                                        scope.launch {
                                            isSendingMessage = true
                                            val ok = enrichmentRepository.sendDirectMessage(p.userId, messageText.trim(), userAuthToken)
                                            isSendingMessage = false
                                            if (ok) {
                                                Toast.makeText(context, "Message sent to @${p.username}!", Toast.LENGTH_SHORT).show()
                                                messageText = ""
                                                showMessageInput = false
                                            } else {
                                                Toast.makeText(context, "Failed to send message", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    }
                                    .padding(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Send,
                                    contentDescription = "Send",
                                    tint = AccentGold,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }

                // Quick Clickable Media List Action Pills: [ 📺 Anime List (N) ] and [ 📖 Manga List (N) ]
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.White.copy(alpha = 0.05f))
                            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
                            .clickable { browsingMediaListType = true }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Anime List (${p.animeCount})",
                                color = Color.White,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.White.copy(alpha = 0.05f))
                            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
                            .clickable { browsingMediaListType = false }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Manga List (${p.mangaCount})",
                                color = Color.White,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                // 3-Tab Switcher: Overview, Feed, Scores & Stats
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(22.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Overview",
                        color = if (selectedTab == 0) Color.White else Color.White.copy(alpha = 0.50f),
                        fontSize = 17.sp,
                        fontWeight = if (selectedTab == 0) FontWeight.Bold else FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                selectedTab = 0
                            }
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                selectedTab = 1
                            }
                    ) {
                        Text(
                            text = "Feed",
                            color = if (selectedTab == 1) Color.White else Color.White.copy(alpha = 0.50f),
                            fontSize = 17.sp,
                            fontWeight = if (selectedTab == 1) FontWeight.Bold else FontWeight.SemiBold
                        )
                        if (p.activities.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(if (selectedTab == 1) AccentGold.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.10f))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "${p.activities.size}",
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
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                selectedTab = 2
                            }
                    )
                }

                if (selectedTab == 0) {
                    UserProfileOverviewTab(
                        profile = p,
                        onOpenMediaList = { isAnime ->
                            if (onOpenMediaList != null) {
                                onOpenMediaList(p.userId, p.username, isAnime)
                            } else {
                                browsingMediaListType = isAnime
                            }
                        },
                        onOpenMediaPreview = onOpenMediaPreview,
                        onOpenCharacter = onOpenCharacter,
                        onOpenStaff = onOpenStaff
                    )
                } else if (selectedTab == 1) {
                    UserProfileFeedTab(
                        activities = p.activities,
                        feedFilter = feedFilter,
                        onFeedFilterChange = { feedFilter = it },
                        onOpenMediaPreview = onOpenMediaPreview
                    )
                } else {
                    UserProfileAnalyticsTab(
                        profile = p,
                        analyticsIsAnime = analyticsIsAnime,
                        onAnalyticsIsAnimeChange = { analyticsIsAnime = it },
                        analyticsMetric = analyticsMetric,
                        onAnalyticsMetricChange = { analyticsMetric = it }
                    )
                }

                Spacer(modifier = Modifier.height(32.dp))
            }
        }
    }
}
}
}
