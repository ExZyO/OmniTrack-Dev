package com.omnitrack.app.ui.screens.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.OmniTrackApplication
import com.omnitrack.app.ui.components.ApiKeyConfigSheet
import com.omnitrack.app.ui.components.BackupRestoreSheet
import com.omnitrack.app.ui.components.TrackerAccountsSheet
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.OnAccentColor
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import kotlinx.coroutines.launch

private data class OnboardingStep(
    val icon: ImageVector,
    val eyebrow: String,
    val title: String,
    val description: String,
    val highlights: List<String>,
    val actionLabel: String? = null
)

/**
 * Skippable 5-step welcome guide explaining trackers, optional BYOK keys,
 * Categories & Groups, and Backup & Restore.
 */
@Composable
fun OnboardingScreen(
    onFinish: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as OmniTrackApplication }
    val prefManager = app.preferenceManager
    val scope = rememberCoroutineScope()

    var showTrackersSheet by remember { mutableStateOf(false) }
    var showApiKeysSheet by remember { mutableStateOf(false) }
    var showBackupSheet by remember { mutableStateOf(false) }

    val steps = remember {
        listOf(
            OnboardingStep(
                icon = Icons.Default.AutoAwesome,
                eyebrow = "STEP 1 OF 5",
                title = "Track Everything in One Place",
                description = "Follow anime, shows, movies, manga, novels, books, games, visual novels, comics, and fanfiction inside a clean AMOLED workspace.",
                highlights = listOf(
                    "Automatic progress tracking across episodes, chapters, volumes, playtime, and pages.",
                    "Cross-medium editions link anime, manga, and novels of the same story together.",
                    "Nothing leaves your device except the services you choose to connect."
                )
            ),
            OnboardingStep(
                icon = Icons.Default.CloudSync,
                eyebrow = "STEP 2 OF 5",
                title = "Connect Your Trackers",
                description = "Link AniList, MyAnimeList, Trakt, Simkl, VNDB, Bangumi, Steam, or Hardcover so your progress stays in sync automatically.",
                highlights = listOf(
                    "Signed-in AniList accounts also unlock community episode and entry comments.",
                    "Two-way sync keeps watch/read progress, scores, and statuses up to date.",
                    "Prefer offline-only tracking? Leave accounts blank anytime."
                ),
                actionLabel = "Open Tracker Accounts"
            ),
            OnboardingStep(
                icon = Icons.Default.Key,
                eyebrow = "STEP 3 OF 5",
                title = "Optional Metadata Keys (BYOK)",
                description = "OmniTrack follows a strict Bring-Your-Own-Key model for optional APIs like TMDb, OMDb, MDBList, IGDB, and Comic Vine.",
                highlights = listOf(
                    "Personal keys are stored securely on your device only.",
                    "Show/movie shelves and multi-source ratings unlock once you enter your free key.",
                    "You can add or update keys anytime in Settings."
                ),
                actionLabel = "Configure API Keys"
            ),
            OnboardingStep(
                icon = Icons.Default.Folder,
                eyebrow = "STEP 4 OF 5",
                title = "Organize with Categories & Groups",
                description = "Use multi-select Categories for status lists and themed Groups to stack franchises, sagas, or trilogies cleanly into folders.",
                highlights = listOf(
                    "Mix anime, manga, novels, and games together inside a single Group.",
                    "Long-press entries in Library to batch-move or assign Categories.",
                    "When adding entries, you can toggle the Category & Group popup in Library Options."
                )
            ),
            OnboardingStep(
                icon = Icons.Default.Restore,
                eyebrow = "STEP 5 OF 5",
                title = "Restore Backup or Start Fresh",
                description = "Switching devices? Restore an existing OmniTrack backup right now, or jump straight into your library.",
                highlights = listOf(
                    "Backups preserve your library, custom artwork, notes, Categories, Groups, and preferences.",
                    "You can reopen this welcome guide anytime from Settings -> Welcome Guide."
                ),
                actionLabel = "Open Backup & Restore"
            )
        )
    }

    val pagerState = rememberPagerState(pageCount = { steps.size })

    val completeOnboarding: () -> Unit = {
        scope.launch {
            prefManager.setHasCompletedOnboarding(true)
            onFinish()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AmoledBlack)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 22.dp, vertical = 12.dp)
    ) {
        // Top bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "OMNITRACK GUIDE",
                fontSize = 11.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 1.2.sp,
                color = AccentGold
            )
            TextButton(onClick = completeOnboarding) {
                Text(
                    text = "Skip",
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextSecondary
                )
            }
        }

        // Step content
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) { pageIdx ->
            val step = steps[pageIdx]
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(AccentGold.copy(alpha = 0.14f))
                        .border(1.dp, AccentGold.copy(alpha = 0.35f), RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = step.icon,
                        contentDescription = null,
                        tint = AccentGold,
                        modifier = Modifier.size(28.dp)
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = step.eyebrow,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp,
                        color = AccentGold
                    )
                    Text(
                        text = step.title,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.ExtraBold,
                        lineHeight = 30.sp,
                        color = TextPrimary
                    )
                    Text(
                        text = step.description,
                        fontSize = 14.5.sp,
                        lineHeight = 21.sp,
                        color = TextSecondary
                    )
                }

                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    step.highlights.forEach { bullet ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Box(
                                modifier = Modifier
                                    .padding(top = 7.dp)
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(AccentGold)
                            )
                            Text(
                                text = bullet,
                                fontSize = 13.5.sp,
                                lineHeight = 20.sp,
                                color = TextPrimary.copy(alpha = 0.9f)
                            )
                        }
                    }
                }

                if (step.actionLabel != null) {
                    Spacer(modifier = Modifier.height(4.dp))
                    OutlinedButton(
                        onClick = {
                            when (pageIdx) {
                                1 -> showTrackersSheet = true
                                2 -> showApiKeysSheet = true
                                4 -> showBackupSheet = true
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, AccentGold.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                    ) {
                        Text(
                            text = step.actionLabel,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = AccentGold
                        )
                    }
                }
            }
        }

        // Indicator dots & Bottom CTA
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp, bottom = 6.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                repeat(steps.size) { idx ->
                    val selected = pagerState.currentPage == idx
                    Box(
                        modifier = Modifier
                            .width(if (selected) 22.dp else 7.dp)
                            .height(7.dp)
                            .clip(CircleShape)
                            .background(if (selected) AccentGold else Color.White.copy(alpha = 0.25f))
                            .clickable {
                                scope.launch { pagerState.animateScrollToPage(idx) }
                            }
                    )
                }
            }

            val isLastPage = pagerState.currentPage == steps.lastIndex
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (pagerState.currentPage > 0) {
                    OutlinedButton(
                        onClick = {
                            scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
                        },
                        shape = RoundedCornerShape(12.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Text(
                            text = "Back",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                    }
                }

                Button(
                    onClick = {
                        if (isLastPage) {
                            completeOnboarding()
                        } else {
                            scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AccentGold,
                        contentColor = OnAccentColor
                    ),
                    modifier = Modifier
                        .weight(1.4f)
                        .height(48.dp)
                ) {
                    Text(
                        text = if (isLastPage) "Get Started" else "Next",
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }

    if (showTrackersSheet) {
        TrackerAccountsSheet(onDismiss = { showTrackersSheet = false })
    }
    if (showApiKeysSheet) {
        ApiKeyConfigSheet(
            preferenceManager = prefManager,
            onDismiss = { showApiKeysSheet = false }
        )
    }
    if (showBackupSheet) {
        BackupRestoreSheet(onDismiss = { showBackupSheet = false })
    }
}
