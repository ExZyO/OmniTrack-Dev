package com.omnitrack.app.ui.components

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.omnitrack.app.OmniTrackApplication
import com.omnitrack.app.data.sync.TrackerTokens
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.DarkSurface
import com.omnitrack.app.ui.theme.DarkSurfaceElevated
import com.omnitrack.app.ui.theme.GlassBorder
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun isServiceConnected(
    service: TrackerServiceId,
    tokens: TrackerTokens,
    mdblistApiKey: String = "",
    mdblistTrackerEnabled: Boolean = false
): Boolean = when (service) {
    TrackerServiceId.ANILIST -> !tokens.anilistToken.isNullOrBlank()
    TrackerServiceId.MAL -> !tokens.malToken.isNullOrBlank()
    TrackerServiceId.BANGUMI -> !tokens.bangumiToken.isNullOrBlank()
    TrackerServiceId.COMICK -> !tokens.comickToken.isNullOrBlank()
    TrackerServiceId.TRAKT -> !tokens.traktToken.isNullOrBlank()
    TrackerServiceId.SIMKL -> !tokens.simklToken.isNullOrBlank()
    TrackerServiceId.MDBLIST -> !tokens.mdblistToken.isNullOrBlank() || (mdblistTrackerEnabled && mdblistApiKey.isNotBlank())
    TrackerServiceId.TMDB -> !tokens.tmdbToken.isNullOrBlank()
    TrackerServiceId.STEAM -> !tokens.steamApiKey.isNullOrBlank() && !tokens.steamId64.isNullOrBlank()
    TrackerServiceId.VNDB -> !tokens.vndbToken.isNullOrBlank()
    TrackerServiceId.HARDCOVER -> !tokens.hardcoverToken.isNullOrBlank()
}

@Composable
internal fun TrackerGroupedRow(
    code: String,
    title: String,
    subtitle: String,
    isConnected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TrackerBrandLogo(
            serviceKey = code,
            size = 30.dp,
            cornerRadius = 6.dp
        )

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (isConnected) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(AccentGold)
                    )
                }
                Text(
                    text = subtitle,
                    fontSize = 12.sp,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = TextSecondary,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
internal fun PinAuthorizeDialog(
    title: String,
    instruction: String,
    codeText: String,
    verifyUrl: String,
    onCopy: () -> Unit,
    onOpenUrl: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(AmoledBlack)
                .border(1.dp, GlassBorder, RoundedCornerShape(20.dp))
                .padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = title,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )
            Text(
                text = "$instruction ($verifyUrl)",
                fontSize = 12.sp,
                color = TextSecondary,
                textAlign = TextAlign.Center
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(AmoledBlack)
                    .border(1.dp, AccentGold.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
                    .padding(vertical = 14.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = codeText,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Black,
                    color = AccentGold,
                    letterSpacing = 4.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onCopy,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, GlassBorder)
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, tint = TextPrimary, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Copy", color = TextPrimary, fontSize = 12.sp)
                }
                Button(
                    onClick = onOpenUrl,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = AmoledBlack),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.OpenInBrowser, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Open Link", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
internal fun TrackerAutomationControlsSection(
    app: OmniTrackApplication
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefManager = app.preferenceManager
    val autoBindEnabled by prefManager.trackerAutoBindEnabled.collectAsState(
        initial = com.omnitrack.app.data.preferences.PreferenceManager.cachedTrackerAutoBindEnabled
    )
    val autoPullEnabled by prefManager.trackerAutoPullEnabled.collectAsState(
        initial = com.omnitrack.app.data.preferences.PreferenceManager.cachedTrackerAutoPullEnabled
    )
    val autoPushEnabled by prefManager.trackerAutoPushEnabled.collectAsState(
        initial = com.omnitrack.app.data.preferences.PreferenceManager.cachedTrackerAutoPushEnabled
    )
    var showUnbindAllDialog by remember { mutableStateOf(false) }
    var isUnbinding by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "AUTOMATION & SYNC CONTROLS",
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.8.sp,
            color = TextSecondary
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(DarkSurface)
                .border(1.dp, GlassBorder, RoundedCornerShape(16.dp))
                .padding(horizontal = 14.dp, vertical = 6.dp)
        ) {
            TrackerAutomationToggleRow(
                title = "Auto-Bind Trackers",
                subtitle = "Automatically match and link tracker IDs when opening details",
                checked = autoBindEnabled,
                onCheckedChange = { enabled ->
                    scope.launch { prefManager.setTrackerAutoBindEnabled(enabled) }
                }
            )
            HorizontalDivider(color = GlassBorder, thickness = 0.5.dp)
            TrackerAutomationToggleRow(
                title = "Auto-Pull from Trackers",
                subtitle = "Automatically fetch progress updates on details open or app return",
                checked = autoPullEnabled,
                onCheckedChange = { enabled ->
                    scope.launch { prefManager.setTrackerAutoPullEnabled(enabled) }
                }
            )
            HorizontalDivider(color = GlassBorder, thickness = 0.5.dp)
            TrackerAutomationToggleRow(
                title = "Auto-Push to Trackers",
                subtitle = "Automatically send progress, status, and ratings to linked trackers",
                checked = autoPushEnabled,
                onCheckedChange = { enabled ->
                    scope.launch { prefManager.setTrackerAutoPushEnabled(enabled) }
                }
            )
            HorizontalDivider(color = GlassBorder, thickness = 0.5.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = !isUnbinding) { showUnbindAllDialog = true }
                    .padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = "Unbind All Trackers (Entire Library)",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFFEF4444)
                    )
                    Text(
                        text = "Unlink tracker IDs from every library entry without deleting local progress or files",
                        fontSize = 11.5.sp,
                        color = TextSecondary
                    )
                }
                if (isUnbinding) {
                    CircularProgressIndicator(
                        color = Color(0xFFEF4444),
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }

    if (showUnbindAllDialog) {
        AlertDialog(
            onDismissRequest = { showUnbindAllDialog = false },
            containerColor = AmoledBlack,
            title = {
                Text(
                    text = "Unbind All Library Trackers?",
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "This removes all linked tracker IDs from every entry in your library. Your entries, watch/read progress, ratings, notes, and local files will stay untouched.",
                    color = TextSecondary,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showUnbindAllDialog = false
                    isUnbinding = true
                    scope.launch {
                        val count = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            val allIds = app.repository.getAllMediaOnce().map { it.id }
                            app.preferenceManager.markAllLibraryTrackersUnbound(allIds)
                            app.repository.unbindAllTrackersInLibrary()
                        }
                        isUnbinding = false
                        Toast.makeText(
                            context,
                            if (count > 0) "Unbound trackers from $count entries" else "No entries had bound trackers",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }) {
                    Text("Unbind All", color = Color(0xFFEF4444), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showUnbindAllDialog = false }) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }
}

@Composable
internal fun TrackerAutomationToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary
            )
            Text(
                text = subtitle,
                fontSize = 11.5.sp,
                color = TextSecondary
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = AmoledBlack,
                checkedTrackColor = AccentGold,
                uncheckedThumbColor = TextSecondary,
                uncheckedTrackColor = Color.White.copy(alpha = 0.14f)
            )
        )
    }
}
