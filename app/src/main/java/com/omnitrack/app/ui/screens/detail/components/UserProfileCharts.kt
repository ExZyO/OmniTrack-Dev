package com.omnitrack.app.ui.screens.detail.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.model.UserStatEntry
import com.omnitrack.app.ui.theme.AccentArctic
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AccentJade
import com.omnitrack.app.ui.theme.AccentRose

/**
 * Deep Analytics Multi-Variation Charts:
 * 1:1 Dartotsu Parity: ColumnChart for Scores, DonutChart for Formats/Statuses/Countries,
 * LineTrendline for Release/Start Years, RadarChart for Genres, and Ranked Bars for others.
 */
internal val analyticsPalette = listOf(
    AccentArctic,          // cyan 0xFF38BDF8
    AccentJade,            // emerald 0xFF10B981
    AccentGold,            // amber gold 0xFFF59E0B
    AccentRose,            // soft red 0xFFF43F5E
    Color(0xFF818CF8),     // indigo
    Color(0xFFF472B6),     // pink
    Color(0xFF38BDF8),     // sky blue
    Color(0xFFFB923C),     // orange
    Color(0xFFA78BFA),     // violet
    Color(0xFF34D399),     // mint
    Color(0xFFFBBF24),     // bright yellow
    Color(0xFFF87171),     // light coral
    Color(0xFF2DD4BF),     // teal
    Color(0xFFE879F9),     // fuchsia
    Color(0xFF60A5FA),     // light blue
    Color(0xFFA3E635)      // lime
)

internal fun formatCategoryEntryLabel(categoryKey: String, label: String, isAnime: Boolean): String {
    if (categoryKey.equals("lengths", ignoreCase = true)) {
        val unit = if (isAnime) "Episodes" else "Chapters"
        val singleUnit = if (isAnime) "Episode" else "Chapter"
        return when {
            label == "1" -> "1 $singleUnit"
            label.contains("-") -> {
                val parts = label.split("-")
                "${parts[0]}–${parts[1]} $unit"
            }
            label.endsWith("+") -> {
                "${label.removeSuffix("+")}+ $unit"
            }
            label.toIntOrNull() != null -> "$label $unit"
            else -> "$label $unit"
        }
    }
    return label
}

@Composable
internal fun AnalyticsCategoryChart(
    categoryKey: String,
    title: String,
    entries: List<UserStatEntry>,
    metric: Int, // 0 = Count, 1 = Time, 2 = Mean Score
    isAnime: Boolean
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = title,
            color = AccentGold,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.8.sp
        )

        when (categoryKey) {
            "scores" -> ScoreColumnChart(entries = entries, metric = metric, isAnime = isAnime)
            "formats", "statuses", "countries" -> {
                if (metric != 2) {
                    DonutRingChart(entries = entries, metric = metric, isAnime = isAnime)
                } else {
                    AnalyticsCategoryBars(entries = entries, metric = metric, isAnime = isAnime, categoryKey = categoryKey)
                }
            }
            "releaseYears", "startYears" -> YearTrendlineChart(entries = entries, metric = metric, isAnime = isAnime)
            "genres" -> {
                GenreRadarChart(entries = entries, metric = metric, isAnime = isAnime)
                AnalyticsCategoryBars(entries = entries, metric = metric, isAnime = isAnime, categoryKey = categoryKey)
            }
            else -> AnalyticsCategoryBars(entries = entries, metric = metric, isAnime = isAnime, categoryKey = categoryKey)
        }
    }
}

@Composable
internal fun ScoreColumnChart(
    entries: List<UserStatEntry>,
    metric: Int,
    isAnime: Boolean
) {
    val map = remember(entries, metric) {
        val m = (1..10).associateWith { 0.0 }.toMutableMap()
        entries.forEach { e ->
            val scoreVal = e.label.toIntOrNull() ?: 0
            if (scoreVal in 1..10) {
                val v = when (metric) {
                    1 -> if (isAnime) e.minutesWatched / 60.0 else e.chaptersRead.toDouble()
                    2 -> e.meanScore
                    else -> e.count.toDouble()
                }
                m[scoreVal] = v
            }
        }
        m
    }
    val maxVal = map.values.maxOrNull()?.coerceAtLeast(1.0) ?: 1.0

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(130.dp)
                .padding(top = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom
        ) {
            for (score in 1..10) {
                val v = map[score] ?: 0.0
                val fraction = (v / maxVal).toFloat().coerceIn(0.04f, 1f)
                val barColor = when {
                    score >= 8 -> AccentJade
                    score >= 6 -> AccentArctic
                    score >= 4 -> AccentGold
                    else -> AccentRose
                }

                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Bottom
                ) {
                    if (v > 0) {
                        Text(
                            text = if (v >= 1000) "${(v / 1000).toInt()}k" else "${v.toInt()}",
                            color = Color.White.copy(alpha = 0.70f),
                            fontSize = 9.sp,
                            maxLines = 1
                        )
                    }
                    Spacer(modifier = Modifier.height(3.dp))
                    Box(
                        modifier = Modifier
                            .width(14.dp)
                            .fillMaxHeight(fraction * 0.78f)
                            .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                            .background(barColor)
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "$score",
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // Score Distribution Tier Legend
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf(
                Triple(AccentJade, "8-10", "Masterpiece"),
                Triple(AccentArctic, "6-7", "Good"),
                Triple(AccentGold, "4-5", "Average"),
                Triple(AccentRose, "1-3", "Low")
            ).forEach { (color, range, label) ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(color)
                    )
                    Text(
                        text = "$range $label",
                        color = Color.White.copy(alpha = 0.70f),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DonutRingChart(
    entries: List<UserStatEntry>,
    metric: Int,
    isAnime: Boolean
) {
    val unitLabel = when (metric) {
        1 -> if (isAnime) "HOURS" else "CHAPTERS"
        2 -> "SCORE"
        else -> "ENTRIES"
    }

    val palette = analyticsPalette

    val validEntries = remember(entries, metric) {
        entries.mapNotNull { e ->
            val v = when (metric) {
                1 -> if (isAnime) e.minutesWatched / 60.0 else e.chaptersRead.toDouble()
                2 -> e.meanScore
                else -> e.count.toDouble()
            }
            if (v > 0) e.label to v else null
        }.sortedByDescending { it.second }.take(8)
    }

    val total = validEntries.sumOf { it.second }.coerceAtLeast(1.0)
    val totalStr = when (metric) {
        1 -> "${total.toInt()}h"
        2 -> "${(total / validEntries.size.coerceAtLeast(1)).toInt()}%"
        else -> "${total.toInt()}"
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier.size(160.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize().padding(12.dp)) {
                var startAngle = -90f
                validEntries.forEachIndexed { i, item ->
                    val sweep = ((item.second / total) * 360f).toFloat()
                    val color = palette[i % palette.size]
                    drawArc(
                        color = color,
                        startAngle = startAngle,
                        sweepAngle = (sweep - 2f).coerceAtLeast(1f),
                        useCenter = false,
                        style = Stroke(width = 18.dp.toPx(), cap = StrokeCap.Round)
                    )
                    startAngle += sweep
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = totalStr,
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = unitLabel,
                    color = Color.White.copy(alpha = 0.50f),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.5.sp
                )
            }
        }

        // Legend Pills
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            validEntries.forEachIndexed { i, item ->
                val pct = ((item.second / total) * 100).toInt()
                val color = palette[i % palette.size]
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(color)
                    )
                    Text(
                        text = "${item.first} ($pct%)",
                        color = Color.White.copy(alpha = 0.75f),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
}

@Composable
internal fun YearTrendlineChart(
    entries: List<UserStatEntry>,
    metric: Int,
    isAnime: Boolean
) {
    val sorted = remember(entries) {
        entries.mapNotNull { e ->
            val yr = e.label.toIntOrNull()
            if (yr != null && yr in 1970..2030) yr to e else null
        }.sortedBy { it.first }
    }
    if (sorted.size < 2) {
        AnalyticsCategoryBars(entries = entries, metric = metric, isAnime = isAnime)
        return
    }

    val values = sorted.map { (_, e) ->
        when (metric) {
            1 -> if (isAnime) e.minutesWatched / 60.0 else e.chaptersRead.toDouble()
            2 -> e.meanScore
            else -> e.count.toDouble()
        }
    }
    val maxV = values.maxOrNull()?.coerceAtLeast(1.0) ?: 1.0

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(110.dp)
                .padding(horizontal = 8.dp)
        ) {
            val w = size.width
            val h = size.height
            val step = w / (sorted.size - 1).coerceAtLeast(1)

            val path = Path()
            val fillPath = Path()

            sorted.forEachIndexed { i, _ ->
                val x = i * step
                val y = h - ((values[i] / maxV).toFloat() * (h - 14.dp.toPx())) - 7.dp.toPx()
                if (i == 0) {
                    path.moveTo(x, y)
                    fillPath.moveTo(x, h)
                    fillPath.lineTo(x, y)
                } else {
                    path.lineTo(x, y)
                    fillPath.lineTo(x, y)
                }
            }
            fillPath.lineTo((sorted.size - 1) * step, h)
            fillPath.close()

            // Gradient fill
            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(
                    listOf(AccentGold.copy(alpha = 0.35f), Color.Transparent)
                )
            )

            // Line
            drawPath(
                path = path,
                color = AccentGold,
                style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
            )

            // Circles at points
            sorted.forEachIndexed { i, _ ->
                val x = i * step
                val y = h - ((values[i] / maxV).toFloat() * (h - 14.dp.toPx())) - 7.dp.toPx()
                drawCircle(color = AccentGold, radius = 3.dp.toPx(), center = androidx.compose.ui.geometry.Offset(x, y))
            }
        }

        // Years along bottom
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = "${sorted.first().first}", color = Color.White.copy(alpha = 0.5f), fontSize = 10.sp)
            if (sorted.size > 2) {
                val mid = sorted[sorted.size / 2].first
                Text(text = "$mid", color = Color.White.copy(alpha = 0.5f), fontSize = 10.sp)
            }
            Text(text = "${sorted.last().first}", color = Color.White.copy(alpha = 0.5f), fontSize = 10.sp)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GenreRadarChart(
    entries: List<UserStatEntry>,
    metric: Int,
    isAnime: Boolean
) {
    val top = remember(entries, metric) {
        entries.map { e ->
            val v = when (metric) {
                1 -> if (isAnime) e.minutesWatched / 60.0 else e.chaptersRead.toDouble()
                2 -> e.meanScore
                else -> e.count.toDouble()
            }
            e.label to v
        }.sortedByDescending { it.second }.take(6)
    }
    if (top.size < 3) return

    val maxV = top.maxOfOrNull { it.second }?.coerceAtLeast(1.0) ?: 1.0

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(180.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize().padding(24.dp)) {
                val cx = size.width / 2f
                val cy = size.height / 2f
                val r = (size.minDimension / 2f) * 0.85f
                val n = top.size
                val angleStep = (2 * Math.PI / n).toFloat()

                // Draw concentric web rings
                for (level in 1..3) {
                    val ringR = r * (level / 3f)
                    val ringPath = Path()
                    for (i in 0 until n) {
                        val angle = -Math.PI / 2 + i * angleStep
                        val x = (cx + ringR * Math.cos(angle)).toFloat()
                        val y = (cy + ringR * Math.sin(angle)).toFloat()
                        if (i == 0) ringPath.moveTo(x, y) else ringPath.lineTo(x, y)
                    }
                    ringPath.close()
                    drawPath(path = ringPath, color = Color.White.copy(alpha = 0.08f), style = Stroke(width = 1.dp.toPx()))
                }

                // Draw data polygon
                val dataPath = Path()
                top.forEachIndexed { i, item ->
                    val angle = -Math.PI / 2 + i * angleStep
                    val dataR = r * (item.second / maxV).toFloat().coerceIn(0.1f, 1f)
                    val x = (cx + dataR * Math.cos(angle)).toFloat()
                    val y = (cy + dataR * Math.sin(angle)).toFloat()
                    if (i == 0) dataPath.moveTo(x, y) else dataPath.lineTo(x, y)
                    val vertexColor = analyticsPalette[i % analyticsPalette.size]
                    drawCircle(color = vertexColor, radius = 4.dp.toPx(), center = androidx.compose.ui.geometry.Offset(x, y))
                }
                dataPath.close()

                drawPath(
                    path = dataPath,
                    color = AccentGold.copy(alpha = 0.20f),
                    style = Fill
                )
                drawPath(
                    path = dataPath,
                    color = AccentGold.copy(alpha = 0.80f),
                    style = Stroke(width = 2.dp.toPx())
                )
            }
        }

        // Explicit Genre Legend Pills
        FlowRow(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            top.forEachIndexed { i, (genre, v) ->
                val displayVal = when (metric) {
                    1 -> if (isAnime) "${v.toInt()}h" else "${v.toInt()} ch"
                    2 -> String.format("%.1f", v)
                    else -> "${v.toInt()}"
                }
                val genreColor = analyticsPalette[i % analyticsPalette.size]
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color.White.copy(alpha = 0.05f))
                        .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(999.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(genreColor))
                    Text(
                        text = "$genre: $displayVal",
                        color = Color.White.copy(alpha = 0.90f),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
}
