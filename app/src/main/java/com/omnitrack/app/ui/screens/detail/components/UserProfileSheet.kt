package com.omnitrack.app.ui.screens.detail.components

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.enrichment.EnrichmentRepository
import com.omnitrack.app.data.model.AnimeCharacterItem
import com.omnitrack.app.data.model.AnimeStaffItem
import com.omnitrack.app.data.model.UserProfileData
import com.omnitrack.app.data.preferences.FallbackBackgroundStyle
import com.omnitrack.app.data.preferences.PresentationSettings
import com.omnitrack.app.ui.components.ArtworkBackdrop
import com.omnitrack.app.ui.components.CoverGlowBox
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import kotlinx.coroutines.launch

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
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var profile by remember { mutableStateOf<UserProfileData?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var isFollowing by remember { mutableStateOf(false) }
    var isSendingFollow by remember { mutableStateOf(false) }
    var selectedTab by remember { mutableIntStateOf(0) }
    var showMessageInput by remember { mutableStateOf(false) }
    var messageText by remember { mutableStateOf("") }
    var isSendingMessage by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var photoViewer by remember { mutableStateOf<Pair<String, String>?>(null) }
    var browsingMediaListType by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val profileScrollState = rememberScrollState()
    val mediaListState = rememberSaveable(browsingMediaListType, saver = LazyListState.Saver) { LazyListState() }
    var feedFilter by remember { mutableStateOf("ALL") }
    var analyticsIsAnime by remember { mutableStateOf(true) }
    var analyticsMetric by remember { mutableIntStateOf(0) }

    val isSelf = remember(username, profile?.username, currentUsername) {
        val target = profile?.username ?: username
        !target.isNullOrBlank() && !currentUsername.isNullOrBlank() && target.equals(currentUsername, ignoreCase = true)
    }

    LaunchedEffect(username, anilistUserId) {
        isLoading = true
        val data = enrichmentRepository.fetchAniListUserProfile(
            username = username,
            userId = anilistUserId,
            userAuthToken = userAuthToken
        )
        profile = data
        if (data != null) isFollowing = data.isFollowing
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
            if (browsingMediaListType != null) mediaListState.firstVisibleItemIndex == 0 && mediaListState.firstVisibleItemScrollOffset == 0
            else profileScrollState.value == 0
        },
        showDragHandle = false,
        maxHeightFraction = 0.92f
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            when (presentationSettings?.fallbackBackgroundStyle) {
                FallbackBackgroundStyle.CINEMATIC_BLUR -> {
                    ArtworkBackdrop(image = backdropBitmap, modifier = Modifier.fillMaxSize())
                    Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)))
                }
                FallbackBackgroundStyle.DOMINANT_COLOR -> {
                    CoverGlowBox(imageUrl = backdropTargetUrl, modifier = Modifier.fillMaxSize()) {}
                    Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)))
                }
                else -> Box(modifier = Modifier.fillMaxSize().background(AmoledBlack))
            }

            Box(modifier = Modifier.fillMaxSize()) {
                val p = profile
                if (isLoading) {
                    Box(modifier = Modifier.fillMaxWidth().height(340.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(modifier = Modifier.size(36.dp), color = AccentGold, strokeWidth = 3.dp)
                    }
                } else if (p == null) {
                    Box(modifier = Modifier.fillMaxWidth().height(280.dp).padding(24.dp), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(text = "User Profile Unavailable", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                            Text(
                                text = "Could not resolve an AniList user profile for $username.",
                                color = Color.White.copy(alpha = 0.70f),
                                fontSize = 13.sp,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                } else if (browsingMediaListType != null) {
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
                    val toggleFollow: () -> Unit = {
                        if (userAuthToken.isNullOrBlank()) {
                            Toast.makeText(context, "Log in with AniList in Settings to follow users", Toast.LENGTH_SHORT).show()
                        } else {
                            scope.launch {
                                isSendingFollow = true
                                val success = enrichmentRepository.toggleFollowUser(p.userId, userAuthToken)
                                if (success) isFollowing = !isFollowing
                                isSendingFollow = false
                            }
                        }
                    }
                    val sendDm: () -> Unit = {
                        if (messageText.isNotBlank()) {
                            if (userAuthToken.isNullOrBlank()) {
                                Toast.makeText(context, "Log in with AniList in Settings to send DMs", Toast.LENGTH_SHORT).show()
                            } else {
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
                        }
                    }

                    Column(modifier = Modifier.fillMaxWidth().verticalScroll(profileScrollState)) {
                        UserProfileHeaderBanner(profile = p, onOpenPhoto = { url, name -> photoViewer = url to name })
                        UserProfileIdentityAndActionsRow(
                            profile = p,
                            isSelf = isSelf,
                            isFollowing = isFollowing,
                            isSendingFollow = isSendingFollow,
                            showOverflowMenu = showOverflowMenu,
                            clipboard = clipboard,
                            onOpenPhoto = { url, name -> photoViewer = url to name },
                            onToggleFollow = toggleFollow,
                            onToggleMessageInput = { showMessageInput = !showMessageInput },
                            onShowOverflowMenuChange = { showOverflowMenu = it }
                        )
                        if (showMessageInput && !isSelf) {
                            UserProfileDirectMessageComposer(
                                username = p.username,
                                messageText = messageText,
                                isSendingMessage = isSendingMessage,
                                onMessageTextChange = { messageText = it },
                                onSendMessage = sendDm
                            )
                        }
                        UserProfileListButtonsAndTabs(
                            animeCount = p.animeCount,
                            mangaCount = p.mangaCount,
                            activityCount = p.activities.size,
                            selectedTab = selectedTab,
                            onBrowseAnime = { browsingMediaListType = true },
                            onBrowseManga = { browsingMediaListType = false },
                            onSelectTab = { selectedTab = it }
                        )
                        when (selectedTab) {
                            0 -> UserProfileOverviewTab(
                                profile = p,
                                onOpenMediaList = { isAnime ->
                                    if (onOpenMediaList != null) onOpenMediaList(p.userId, p.username, isAnime)
                                    else browsingMediaListType = isAnime
                                },
                                onOpenMediaPreview = onOpenMediaPreview,
                                onOpenCharacter = onOpenCharacter,
                                onOpenStaff = onOpenStaff
                            )
                            1 -> UserProfileFeedTab(
                                activities = p.activities,
                                feedFilter = feedFilter,
                                onFeedFilterChange = { feedFilter = it },
                                onOpenMediaPreview = onOpenMediaPreview
                            )
                            else -> UserProfileAnalyticsTab(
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
