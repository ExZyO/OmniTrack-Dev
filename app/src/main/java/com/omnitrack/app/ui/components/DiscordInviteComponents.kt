package com.omnitrack.app.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.OnAccentColor
import com.omnitrack.app.ui.theme.TextMuted
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary

const val DISCORD_INVITE_URL = "https://discord.gg/B6TZhyatE5"
val GITHUB_REPO_URL: String
    get() = "https://github.com/${com.omnitrack.app.BuildConfig.GITHUB_REPO}"

fun openDiscordInvite(context: Context) {
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(DISCORD_INVITE_URL)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}

fun openGitHubRepo(context: Context) {
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(GITHUB_REPO_URL)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}

val GitHubMarkIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "GitHubMark",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        path(
            fill = SolidColor(Color.White),
            pathFillType = PathFillType.EvenOdd
        ) {
            moveTo(12f, 2f)
            curveTo(6.477f, 2f, 2f, 6.484f, 2f, 12.017f)
            curveTo(2f, 16.442f, 4.865f, 20.197f, 8.839f, 21.522f)
            curveTo(9.339f, 21.615f, 9.521f, 21.305f, 9.521f, 21.039f)
            curveTo(9.521f, 20.802f, 9.512f, 20.015f, 9.508f, 19.181f)
            curveTo(6.726f, 19.786f, 6.139f, 17.997f, 6.139f, 17.997f)
            curveTo(5.684f, 16.84f, 5.029f, 16.532f, 5.029f, 16.532f)
            curveTo(4.121f, 15.91f, 5.098f, 15.922f, 5.098f, 15.922f)
            curveTo(6.101f, 15.993f, 6.629f, 16.954f, 6.629f, 16.954f)
            curveTo(7.521f, 18.485f, 8.97f, 18.043f, 9.541f, 17.786f)
            curveTo(9.631f, 17.139f, 9.889f, 16.697f, 10.175f, 16.447f)
            curveTo(7.954f, 16.194f, 5.62f, 15.335f, 5.62f, 11.498f)
            curveTo(5.62f, 10.405f, 6.01f, 9.511f, 6.649f, 8.81f)
            curveTo(6.546f, 8.557f, 6.203f, 7.539f, 6.747f, 6.162f)
            curveTo(6.747f, 6.162f, 7.587f, 5.892f, 9.497f, 7.188f)
            curveTo(10.295f, 6.966f, 11.15f, 6.855f, 12f, 6.851f)
            curveTo(12.85f, 6.855f, 13.705f, 6.966f, 14.505f, 7.188f)
            curveTo(16.413f, 5.892f, 17.251f, 6.162f, 17.251f, 6.162f)
            curveTo(17.797f, 7.539f, 17.454f, 8.557f, 17.351f, 8.81f)
            curveTo(17.991f, 9.511f, 18.38f, 10.405f, 18.38f, 11.498f)
            curveTo(18.38f, 15.345f, 16.042f, 16.191f, 13.816f, 16.439f)
            curveTo(14.175f, 16.749f, 14.495f, 17.36f, 14.495f, 18.296f)
            curveTo(14.495f, 19.637f, 14.483f, 20.719f, 14.483f, 21.039f)
            curveTo(14.483f, 21.307f, 14.663f, 21.62f, 15.171f, 21.521f)
            curveTo(19.141f, 20.194f, 22f, 16.441f, 22f, 12.017f)
            curveTo(22f, 6.484f, 17.523f, 2f, 12f, 2f)
            close()
        }
    }.build()
}

val DiscordClydeIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "DiscordClyde",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        path(
            fill = SolidColor(Color.White),
            pathFillType = PathFillType.NonZero
        ) {
            moveTo(20.317f, 4.37f)
            curveTo(18.787f, 3.668f, 17.147f, 3.158f, 15.432f, 2.855f)
            curveTo(15.398f, 2.849f, 15.364f, 2.865f, 15.353f, 2.892f)
            curveTo(15.143f, 3.267f, 14.909f, 3.756f, 14.745f, 4.142f)
            curveTo(12.927f, 3.869f, 11.119f, 3.869f, 9.258f, 4.142f)
            curveTo(9.094f, 3.748f, 8.851f, 3.267f, 8.641f, 2.892f)
            curveTo(8.629f, 2.865f, 8.596f, 2.849f, 8.562f, 2.855f)
            curveTo(6.847f, 3.157f, 5.207f, 3.668f, 3.677f, 4.37f)
            curveTo(3.663f, 4.376f, 3.652f, 4.386f, 3.645f, 4.397f)
            curveTo(0.533f, 9.046f, -0.32f, 13.58f, 0.099f, 18.057f)
            curveTo(0.101f, 18.081f, 0.114f, 18.103f, 0.13f, 18.114f)
            curveTo(2.183f, 19.622f, 4.172f, 20.537f, 6.123f, 21.144f)
            curveTo(6.154f, 21.154f, 6.188f, 21.143f, 6.207f, 21.116f)
            curveTo(6.669f, 20.486f, 7.081f, 19.821f, 7.433f, 19.122f)
            curveTo(7.454f, 19.081f, 7.434f, 19.032f, 7.392f, 19.016f)
            curveTo(6.739f, 18.768f, 6.118f, 18.466f, 5.52f, 18.124f)
            curveTo(5.473f, 18.097f, 5.47f, 18.03f, 5.512f, 17.996f)
            curveTo(5.638f, 17.902f, 5.764f, 17.804f, 5.884f, 17.704f)
            curveTo(5.906f, 17.686f, 5.936f, 17.682f, 5.961f, 17.694f)
            curveTo(9.889f, 19.487f, 14.141f, 19.487f, 18.023f, 17.694f)
            curveTo(18.049f, 17.682f, 18.079f, 17.686f, 18.101f, 17.704f)
            curveTo(18.221f, 17.802f, 18.347f, 17.902f, 18.474f, 17.996f)
            curveTo(18.516f, 18.03f, 18.514f, 18.097f, 18.468f, 18.123f)
            curveTo(17.87f, 18.472f, 17.248f, 18.768f, 16.595f, 19.015f)
            curveTo(16.553f, 19.031f, 16.533f, 19.081f, 16.554f, 19.122f)
            curveTo(16.914f, 19.82f, 17.326f, 20.484f, 17.779f, 21.115f)
            curveTo(17.798f, 21.142f, 17.832f, 21.153f, 17.863f, 21.143f)
            curveTo(19.824f, 20.536f, 21.813f, 19.621f, 23.865f, 18.113f)
            curveTo(23.882f, 18.101f, 23.895f, 18.08f, 23.897f, 18.059f)
            curveTo(24.397f, 12.882f, 23.059f, 8.385f, 20.348f, 4.399f)
            curveTo(20.342f, 4.387f, 20.331f, 4.377f, 20.317f, 4.37f)
            close()
            moveTo(8.02f, 15.33f)
            curveTo(6.837f, 15.33f, 5.863f, 14.245f, 5.863f, 12.911f)
            curveTo(5.863f, 11.578f, 6.819f, 10.492f, 8.02f, 10.492f)
            curveTo(9.23f, 10.492f, 10.196f, 11.588f, 10.177f, 12.912f)
            curveTo(10.177f, 14.245f, 9.221f, 15.33f, 8.02f, 15.33f)
            close()
            moveTo(15.995f, 15.33f)
            curveTo(14.812f, 15.33f, 13.838f, 14.245f, 13.838f, 12.911f)
            curveTo(13.838f, 11.578f, 14.793f, 10.492f, 15.995f, 10.492f)
            curveTo(17.205f, 10.492f, 18.171f, 11.588f, 18.152f, 12.912f)
            curveTo(18.152f, 14.245f, 17.206f, 15.33f, 15.995f, 15.33f)
            close()
        }
    }.build()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiscordCommunityBottomSheet(
    onJoin: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        modifier = Modifier.safeSheetInsets(),
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = AmoledBlack,
        contentColor = TextPrimary,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .width(38.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.22f))
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "WHAT'S NEW · COMMUNITY",
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 1.1.sp,
                    color = AccentGold
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(AccentGold.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = DiscordClydeIcon,
                            contentDescription = null,
                            tint = AccentGold,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Text(
                        text = "Join the OmniTrack Discord",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                }

                Text(
                    text = "We now have an official Discord server! Join to report any bugs, share feedback, suggest features, and get notified about new updates.",
                    fontSize = 13.5.sp,
                    color = TextSecondary,
                    lineHeight = 19.sp
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(AccentGold)
                        .clickable(onClick = onJoin),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = DiscordClydeIcon,
                            contentDescription = null,
                            tint = OnAccentColor,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Join Discord Server",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = OnAccentColor
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White.copy(alpha = 0.08f))
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Maybe Later",
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                }
            }

            Text(
                text = "You can also find the Discord icon at the bottom of Settings.",
                fontSize = 11.5.sp,
                color = TextMuted,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 4.dp)
            )
        }
    }
}
