package com.omnitrack.app.ui.components

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.sync.TrackerImportResult
import com.omnitrack.app.data.sync.TrackerTokens
import com.omnitrack.app.data.sync.VerificationState
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.DarkSurfaceCard
import com.omnitrack.app.ui.theme.DarkSurfaceElevated
import com.omnitrack.app.ui.theme.GlassBorder
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun TrackerAccountDetailView(
    service: TrackerServiceId,
    tokens: TrackerTokens,
    mdblistApiKey: String = "",
    mdblistTrackerEnabled: Boolean = false,
    verificationState: VerificationState,
    onBack: () -> Unit,
    onRefreshCheck: () -> Unit,
    onLaunchOAuth: () -> Unit,
    onTraktDeviceCode: () -> Unit,
    onMdblistOAuthSignIn: () -> Unit = {},
    onSaveManualToken: (String) -> Unit,
    onSaveSteam: (String, String) -> Unit,
    onImportLibrary: suspend () -> TrackerImportResult?,
    onSyncNow: suspend () -> String,
    onDisconnect: () -> Unit,
    onTmdbSignIn: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val connected = isServiceConnected(service, tokens, mdblistApiKey, mdblistTrackerEnabled)

    var isImporting by remember(service) { mutableStateOf(false) }
    var lastImportResult by remember(service) { mutableStateOf<TrackerImportResult?>(null) }
    var isSyncingNow by remember(service) { mutableStateOf(false) }
    var lastSyncMessage by remember(service) { mutableStateOf<String?>(null) }

    var manualTokenInput by remember(service, mdblistApiKey) {
        mutableStateOf(if (service == TrackerServiceId.MDBLIST) mdblistApiKey else "")
    }
    var showTokenText by remember { mutableStateOf(false) }

    var steamKeyInput by remember(service, tokens.steamApiKey) { mutableStateOf(tokens.steamApiKey.orEmpty()) }
    var steamIdInput by remember(service, tokens.steamId64) { mutableStateOf(tokens.steamId64.orEmpty()) }
    var showSteamKey by remember { mutableStateOf(false) }

    // Back Header
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack, modifier = Modifier.size(38.dp)) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Back",
                tint = TextPrimary
            )
        }
        Spacer(modifier = Modifier.width(4.dp))
        TrackerBrandLogo(
            serviceKey = service.name.lowercase(),
            size = 28.dp,
            cornerRadius = 6.dp
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = service.title,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )
            Text(
                text = service.subtitle,
                fontSize = 12.sp,
                color = TextSecondary
            )
        }
        if (connected) {
            IconButton(onClick = onRefreshCheck, modifier = Modifier.size(36.dp)) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = "Re-check connection",
                    tint = AccentGold,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }

    // Connected Summary Panel
    if (connected) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(DarkSurfaceElevated)
                .border(1.dp, GlassBorder, RoundedCornerShape(16.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(AccentGold)
                )
                val statusLabel = when (verificationState) {
                    is VerificationState.Verified -> "Signed in as ${verificationState.username}"
                    is VerificationState.Checking -> "Verifying account..."
                    is VerificationState.Failed -> "Verification warning: ${verificationState.message}"
                    VerificationState.Idle -> "Connected"
                }
                Text(
                    text = statusLabel,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary
                )
            }

            if (service == TrackerServiceId.TMDB || service == TrackerServiceId.COMICK) {
                if (service == TrackerServiceId.TMDB) {
                    val hasTmdbSession = !tokens.tmdbSessionId.isNullOrBlank()
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (hasTmdbSession) AccentGold.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.06f))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = if (hasTmdbSession) "Write sync active" else "Read-only API key",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (hasTmdbSession) AccentGold else TextSecondary
                        )
                    }
                    Text(
                        text = if (hasTmdbSession) {
                            "Signed in with TMDb user session — ratings push automatically and metadata/adaptations stay synced."
                        } else {
                            "API key handles Movie & Show metadata automatically. Sign in to TMDb to push personal ratings."
                        },
                        fontSize = 12.sp,
                        color = TextSecondary
                    )
                    Button(
                        onClick = onTmdbSignIn,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (hasTmdbSession) DarkSurfaceCard else AccentGold,
                            contentColor = if (hasTmdbSession) TextPrimary else AmoledBlack
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth().height(42.dp)
                    ) {
                        Text(
                            text = if (hasTmdbSession) "Re-authorize TMDb Session" else "Sign in to TMDb (Enable Sync)",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                } else {
                    Text(
                        text = "Connected for chapter progress syncing while reading Manga.",
                        fontSize = 12.sp,
                        color = TextSecondary
                    )
                }
            } else {
                Button(
                    onClick = {
                        if (!isImporting) {
                            scope.launch {
                                isImporting = true
                                try {
                                    val result = onImportLibrary()
                                    lastImportResult = result
                                    result?.error?.let { error ->
                                        Toast.makeText(context, error, Toast.LENGTH_LONG).show()
                                    }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    val result = TrackerImportResult(0, 0, 0, e.message ?: "Import failed")
                                    lastImportResult = result
                                    Toast.makeText(context, result.error ?: "Import failed", Toast.LENGTH_LONG).show()
                                } finally {
                                    isImporting = false
                                }
                            }
                        }
                    },
                    enabled = !isImporting,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AccentGold,
                        contentColor = AmoledBlack
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(46.dp)
                ) {
                    if (isImporting) {
                        CircularProgressIndicator(
                            color = AmoledBlack,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Importing ${service.title} Library...", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    } else {
                        Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Import Full Library", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            lastImportResult?.let { res ->
                val summaryMsg = res.error
                    ?: "Imported ${res.imported} new · Updated ${res.updated} · Up to date ${res.skipped}"
                Text(
                    text = summaryMsg,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (res.error != null) Color(0xFFFCA5A5) else AccentGold
                )
            }

            if (verificationState is VerificationState.Failed &&
                (verificationState.message.contains("expired", ignoreCase = true) ||
                    verificationState.message.contains("401") ||
                    verificationState.message.contains("403")) &&
                service in listOf(
                    TrackerServiceId.ANILIST,
                    TrackerServiceId.MAL,
                    TrackerServiceId.TRAKT,
                    TrackerServiceId.SIMKL,
                    TrackerServiceId.BANGUMI,
                    TrackerServiceId.COMICK
                )
            ) {
                Button(
                    onClick = onLaunchOAuth,
                    colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = AmoledBlack),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth().height(42.dp)
                ) {
                    Text("Reconnect ${service.title}", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }

            lastSyncMessage?.let { msg ->
                val isError = msg.contains("failed", ignoreCase = true) ||
                    msg.contains("error", ignoreCase = true) ||
                    msg.contains("expired", ignoreCase = true)
                Text(
                    text = msg,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (isError) Color(0xFFFCA5A5) else AccentGold
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        if (!isSyncingNow) {
                            scope.launch {
                                isSyncingNow = true
                                try {
                                    lastSyncMessage = onSyncNow()
                                } finally {
                                    isSyncingNow = false
                                }
                            }
                        }
                    },
                    enabled = !isSyncingNow,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, GlassBorder),
                    modifier = Modifier.weight(1f)
                ) {
                    if (isSyncingNow) {
                        CircularProgressIndicator(
                            color = AccentGold,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Syncing...", color = TextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    } else {
                        Text("Sync Now", color = TextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                }

                OutlinedButton(
                    onClick = onDisconnect,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, Color(0xFF7F1D1D)),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Sign Out", color = Color(0xFFFCA5A5), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }

    // Connect / Credentials Form
    if (service == TrackerServiceId.STEAM) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(DarkSurfaceElevated)
                .border(1.dp, GlassBorder, RoundedCornerShape(16.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = if (connected) "Update Steam Credentials" else "Connect Steam",
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )
            Text(
                text = "Make sure Steam Profile & Game Details are public so owned games and playtime can import.",
                fontSize = 12.sp,
                color = TextSecondary
            )

            DetailTextInputRow(
                label = "Steam Web API Key",
                value = steamKeyInput,
                onValueChange = { steamKeyInput = it },
                placeholder = "32-character key from steamcommunity.com/dev/apikey",
                isMasked = !showSteamKey,
                onToggleMask = { showSteamKey = !showSteamKey }
            )

            DetailTextInputRow(
                label = "SteamID64 or Profile URL",
                value = steamIdInput,
                onValueChange = { steamIdInput = it },
                placeholder = "76561198... or custom profile name",
                isMasked = false,
                onToggleMask = null
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://steamcommunity.com/dev/apikey")))
                    },
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, GlassBorder),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Get API Key", color = TextPrimary, fontSize = 12.sp)
                }
                Button(
                    onClick = { onSaveSteam(steamKeyInput, steamIdInput) },
                    enabled = steamKeyInput.isNotBlank() && steamIdInput.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = AmoledBlack),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Save & Verify", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    } else if (!connected) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(DarkSurfaceElevated)
                .border(1.dp, GlassBorder, RoundedCornerShape(16.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val supportsBrowserSignIn = service in listOf(
                TrackerServiceId.ANILIST,
                TrackerServiceId.MAL,
                TrackerServiceId.TRAKT,
                TrackerServiceId.SIMKL,
                TrackerServiceId.BANGUMI,
                TrackerServiceId.COMICK
            )

            if (supportsBrowserSignIn) {
                Button(
                    onClick = onLaunchOAuth,
                    colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = AmoledBlack),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(46.dp)
                ) {
                    Text(
                        text = if (service == TrackerServiceId.SIMKL) "Connect with SIMKL PIN" else "Sign in with ${service.title}",
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                if (service == TrackerServiceId.TRAKT) {
                    OutlinedButton(
                        onClick = onTraktDeviceCode,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, GlassBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Use 8-Character TV Activation Code", color = TextPrimary, fontSize = 12.5.sp)
                    }
                }
            } else {
                val tokenUrl = when (service) {
                    TrackerServiceId.VNDB -> "https://vndb.org/u/tokens"
                    TrackerServiceId.TMDB -> "https://www.themoviedb.org/settings/api"
                    TrackerServiceId.MDBLIST -> "https://mdblist.com/preferences/"
                    TrackerServiceId.HARDCOVER -> "https://hardcover.app/account/api"
                    else -> ""
                }
                if (service == TrackerServiceId.MDBLIST) {
                    Button(
                        onClick = { onMdblistOAuthSignIn() },
                        colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = AmoledBlack),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Sign in with MDBList Account", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                    Text(
                        text = "Connect directly with your MDBList account, or paste a personal API key below.",
                        fontSize = 11.5.sp,
                        color = TextSecondary
                    )
                }
                DetailTextInputRow(
                    label = if (service == TrackerServiceId.MDBLIST) "Personal API Key (Optional)" else "${service.title} Personal Token",
                    value = manualTokenInput,
                    onValueChange = { manualTokenInput = it },
                    placeholder = if (service == TrackerServiceId.MDBLIST) "Paste MDBList API key" else "Paste personal API token",
                    isMasked = !showTokenText,
                    onToggleMask = { showTokenText = !showTokenText }
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (tokenUrl.isNotEmpty()) {
                        OutlinedButton(
                            onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(tokenUrl))) },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, GlassBorder),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = if (service == TrackerServiceId.MDBLIST) "Get API Key" else "Create Token",
                                color = TextPrimary,
                                fontSize = 12.sp
                            )
                        }
                    }
                    Button(
                        onClick = { onSaveManualToken(manualTokenInput) },
                        enabled = manualTokenInput.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = AmoledBlack),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Save & Connect", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

    Spacer(modifier = Modifier.height(14.dp))
}

@Composable
internal fun DetailTextInputRow(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    isMasked: Boolean,
    onToggleMask: (() -> Unit)?
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(text = label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextSecondary)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(DarkSurfaceCard)
                .border(1.dp, GlassBorder, RoundedCornerShape(10.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                visualTransformation = if (isMasked) PasswordVisualTransformation() else VisualTransformation.None,
                modifier = Modifier.weight(1f),
                textStyle = TextStyle(color = TextPrimary, fontSize = 13.sp),
                cursorBrush = SolidColor(AccentGold),
                decorationBox = { inner ->
                    if (value.isEmpty()) {
                        Text(placeholder, color = TextSecondary.copy(alpha = 0.6f), fontSize = 12.sp)
                    }
                    inner()
                }
            )
            if (onToggleMask != null) {
                IconButton(onClick = onToggleMask, modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = if (isMasked) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                        contentDescription = null,
                        tint = TextSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}
