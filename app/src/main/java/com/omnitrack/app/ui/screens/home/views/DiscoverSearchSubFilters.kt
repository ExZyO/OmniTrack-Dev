package com.omnitrack.app.ui.screens.home.views

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.ui.screens.home.BookUnderlineFilterBar
import com.omnitrack.app.ui.screens.home.ComicUnderlineFilterBar
import com.omnitrack.app.ui.screens.home.GameUnderlineFilterBar
import com.omnitrack.app.ui.screens.home.VnUnderlineFilterBar
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.TextSecondary

@Composable
internal fun DiscoverSubFilterBars(
    selectedFilter: MediaType,
    subFilters: DiscoverSubFilterState,
    onUpdateSubFilters: (DiscoverSubFilterState) -> Unit,
    onOpenFanficImport: (String, Int) -> Unit
) {
    when (selectedFilter) {
        MediaType.MANGA -> DiscoverUnderlineSubRow(
            options = listOf("ALL" to "All", "MANGA" to "Manga", "MANHWA" to "Manhwa", "MANHUA" to "Manhua"),
            selectedKey = subFilters.manga,
            onSelect = { onUpdateSubFilters(subFilters.copy(manga = it)) }
        )
        MediaType.NOVEL -> DiscoverUnderlineSubRow(
            options = listOf("ALL" to "All", "LIGHT_NOVEL" to "Light Novel", "WEB_NOVEL" to "Web Novel"),
            selectedKey = subFilters.novel,
            onSelect = { onUpdateSubFilters(subFilters.copy(novel = it)) }
        )
        MediaType.VISUAL_NOVEL -> VnUnderlineFilterBar(
            selectedOrigin = subFilters.vnOrigin,
            selectedLength = subFilters.vnLength,
            onOriginSelected = { onUpdateSubFilters(subFilters.copy(vnOrigin = it)) },
            onLengthSelected = { onUpdateSubFilters(subFilters.copy(vnLength = it)) },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
        )
        MediaType.GAME -> GameUnderlineFilterBar(
            selectedPlatform = subFilters.gamePlatform,
            selectedCompletion = null,
            onPlatformSelected = { onUpdateSubFilters(subFilters.copy(gamePlatform = it)) },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
        )
        MediaType.BOOK -> BookUnderlineFilterBar(
            selectedFormat = subFilters.bookFormat,
            selectedCategory = subFilters.bookCategory,
            onFormatSelected = { onUpdateSubFilters(subFilters.copy(bookFormat = it)) },
            onCategorySelected = { onUpdateSubFilters(subFilters.copy(bookCategory = it)) },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
        )
        MediaType.COMIC -> ComicUnderlineFilterBar(
            selectedPublisher = subFilters.comicPublisher,
            selectedFormat = subFilters.comicFormat,
            onPublisherSelected = { onUpdateSubFilters(subFilters.copy(comicPublisher = it)) },
            onFormatSelected = { onUpdateSubFilters(subFilters.copy(comicFormat = it)) },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
        )
        MediaType.FANFICTION -> Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(AccentGold.copy(alpha = 0.18f))
                    .clickable { onOpenFanficImport("", 0) }
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = null, tint = AccentGold, modifier = Modifier.size(13.dp))
                Text("Import URL / Sites", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = AccentGold)
            }
            listOf("ALL" to "Any Rating", "G" to "G", "T" to "T", "M" to "M", "E" to "E").forEach { (k, lbl) ->
                val sel = subFilters.fanficRating == k
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (sel) AccentGold.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f))
                        .clickable { onUpdateSubFilters(subFilters.copy(fanficRating = k)) }
                        .padding(horizontal = 9.dp, vertical = 4.dp)
                ) {
                    Text(lbl, fontSize = 11.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium, color = if (sel) AccentGold else TextSecondary)
                }
            }
            listOf("ALL" to "Any Status", "COMPLETE" to "Complete", "ONGOING" to "Ongoing").forEach { (k, lbl) ->
                val sel = subFilters.fanficStatus == k
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (sel) AccentGold.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f))
                        .clickable { onUpdateSubFilters(subFilters.copy(fanficStatus = k)) }
                        .padding(horizontal = 9.dp, vertical = 4.dp)
                ) {
                    Text(lbl, fontSize = 11.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium, color = if (sel) AccentGold else TextSecondary)
                }
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (subFilters.fanficCrossoverOnly) AccentGold.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f))
                    .clickable { onUpdateSubFilters(subFilters.copy(fanficCrossoverOnly = !subFilters.fanficCrossoverOnly)) }
                    .padding(horizontal = 9.dp, vertical = 4.dp)
            ) {
                Text("Crossovers", fontSize = 11.sp, fontWeight = if (subFilters.fanficCrossoverOnly) FontWeight.Bold else FontWeight.Medium, color = if (subFilters.fanficCrossoverOnly) AccentGold else TextSecondary)
            }
        }
        else -> Unit
    }
}

@Composable
private fun DiscoverUnderlineSubRow(
    options: List<Pair<String, String>>,
    selectedKey: String,
    onSelect: (String) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        options.forEach { (key, label) ->
            val isSubSelected = selectedKey == key
            Column(
                modifier = Modifier.width(IntrinsicSize.Max).clickable { onSelect(key) },
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = label,
                    fontSize = 12.sp,
                    fontWeight = if (isSubSelected) FontWeight.Bold else FontWeight.Medium,
                    color = if (isSubSelected) AccentGold else TextSecondary
                )
                Spacer(modifier = Modifier.height(4.dp))
                Box(modifier = Modifier.fillMaxWidth().height(1.5.dp).background(if (isSubSelected) AccentGold else Color.Transparent))
            }
        }
    }
}

@Composable
internal fun DiscoverAiResolutionBanner(aiResolutionBanner: String) {
    val isErrorBanner = aiResolutionBanner.startsWith("ERR::")
    val displayBanner = if (isErrorBanner) aiResolutionBanner.removePrefix("ERR::") else aiResolutionBanner
    val bannerBg = if (isErrorBanner) Color(0xFFEF4444).copy(alpha = 0.12f) else AccentGold.copy(alpha = 0.12f)
    val bannerFg = if (isErrorBanner) Color(0xFFFCA5A5) else AccentGold
    Spacer(modifier = Modifier.height(8.dp))
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(bannerBg)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(imageVector = Icons.Default.AutoAwesome, contentDescription = null, tint = bannerFg, modifier = Modifier.size(16.dp))
        Text(text = displayBanner, fontSize = 11.5.sp, color = bannerFg, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
