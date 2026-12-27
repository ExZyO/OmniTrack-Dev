package com.omnitrack.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.OmniTrackApplication
import com.omnitrack.app.data.cache.ArtworkStorageBreakdown
import com.omnitrack.app.data.cache.CoverCacheStorageStats
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.TextMuted
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary

@Composable
internal fun ArtworkStorageBreakdownSection(
    app: OmniTrackApplication,
    refreshKey: Any
) {
    var breakdown by remember { mutableStateOf<ArtworkStorageBreakdown?>(null) }
    var manualRefreshNonce by remember { mutableIntStateOf(0) }

    LaunchedEffect(refreshKey, manualRefreshNonce) {
        breakdown = CoverCacheStorageStats.compute(app)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        HorizontalDivider(color = Color.White.copy(alpha = 0.06f), thickness = 0.6.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Artwork Storage Used",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary
            )
            Text(
                text = breakdown?.let { CoverCacheStorageStats.formatBytes(it.totalBytes) } ?: "Calculating…",
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold,
                color = AccentGold,
                modifier = Modifier.clickable { manualRefreshNonce++ }
            )
        }
        val b = breakdown
        if (b != null) {
            StorageLineRow("Covers", CoverCacheStorageStats.formatBytes(b.coversBytes))
            StorageLineRow("Banners", CoverCacheStorageStats.formatBytes(b.bannersBytes))
            StorageLineRow("Title Art (Logos)", CoverCacheStorageStats.formatBytes(b.titleArtBytes))
            StorageLineRow("Image Cache & Other", CoverCacheStorageStats.formatBytes(b.otherCacheBytes))
        }
    }
}

@Composable
private fun StorageLineRow(label: String, sizeText: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, fontSize = 11.5.sp, color = TextSecondary)
        Text(text = sizeText, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = TextMuted)
    }
}
