package com.omnitrack.app.ui.screens.reader

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.ClickableText
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.TextUnitType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.omnitrack.app.data.db.entity.ReaderHighlightEntity
import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.data.reader.CompiledReplaceRule
import com.omnitrack.app.data.reader.EpubBlock
import com.omnitrack.app.data.reader.ReaderTextReplacer
import java.io.File

private val LINK_NIGHT_BLUE = Color(0xFF8A94D6)
private val NOTE_ACCENT_BAR = Color(0xFFC49A6C)
private val SCENARIO_BORDER_GRAY = Color(0xFF666666)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ReaderChapterBlockItem(
    block: EpubBlock,
    blockIndex: Int,
    settings: ReaderThemeSettings,
    canvasTextColor: Color,
    bodyFontFamily: FontFamily,
    baseFontStyle: FontStyle,
    textAlign: TextAlign,
    indentPrefix: String,
    compiledReplaceRules: List<CompiledReplaceRule>,
    blockHighlights: List<ReaderHighlightEntity>,
    onToggleOverlayOrStopScroll: () -> Unit,
    onLinkClick: (href: String, label: String) -> Unit,
    onTapHighlight: (ReaderHighlightEntity, String) -> Unit,
    onLongPressParagraph: (blockIndex: Int, paragraphText: String, existing: ReaderHighlightEntity?) -> Unit,
    onOpenIllustration: (filePath: String) -> Unit
) {
    when (block) {
        is EpubBlock.Heading -> {
            val headingText = remember(block.text, compiledReplaceRules) {
                ReaderTextReplacer.apply(block.text, compiledReplaceRules)
            }
            val headingSize = when (block.level) {
                1 -> settings.fontSizeSp + 6f
                2 -> settings.fontSizeSp + 4f
                else -> settings.fontSizeSp + 2f
            }
            Text(
                text = headingText,
                color = canvasTextColor,
                fontSize = headingSize.sp,
                lineHeight = (headingSize * 1.24f).sp,
                fontWeight = FontWeight.Bold,
                fontFamily = bodyFontFamily,
                textAlign = if (block.isCentered) TextAlign.Center else TextAlign.Start,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 18.dp, bottom = 10.dp)
                    .clickable { onToggleOverlayOrStopScroll() }
            )
        }

        is EpubBlock.Paragraph -> {
            val effectiveBlock = remember(block, compiledReplaceRules) {
                ReaderTextReplacer.applyToParagraph(block, compiledReplaceRules)
            }
            val effectivePrefix = when {
                effectiveBlock.listPrefix != null -> effectiveBlock.listPrefix
                effectiveBlock.isCentered || effectiveBlock.isRightAligned || effectiveBlock.isFootnote || effectiveBlock.isBlockquote -> ""
                else -> indentPrefix
            }
            val hasNoteHighlight = blockHighlights.any { !it.noteText.isNullOrBlank() }
            val annotated = remember(effectiveBlock, blockHighlights, effectivePrefix) {
                buildParagraphAnnotatedString(
                    block = effectiveBlock,
                    indentPrefix = effectivePrefix,
                    highlights = blockHighlights
                )
            }
            val hasLinks = effectiveBlock.spans.any { !it.linkHref.isNullOrBlank() }
            val effFontSize = if (effectiveBlock.isFootnote) {
                (settings.fontSizeSp - 2.5f).coerceAtLeast(13f)
            } else {
                settings.fontSizeSp
            }
            val paragraphStyle = TextStyle(
                color = if (effectiveBlock.isFootnote) canvasTextColor.copy(alpha = 0.80f) else canvasTextColor,
                fontSize = effFontSize.sp,
                lineHeight = (effFontSize * settings.lineHeightMultiplier).sp,
                fontFamily = bodyFontFamily,
                fontStyle = if (effectiveBlock.isBlockquote) FontStyle.Italic else baseFontStyle,
                textAlign = when {
                    effectiveBlock.isCentered -> TextAlign.Center
                    effectiveBlock.isRightAligned -> TextAlign.End
                    else -> textAlign
                }
            )
            val blockModifier = Modifier
                .fillMaxWidth()
                .then(
                    when {
                        effectiveBlock.isFootnote -> Modifier
                            .padding(top = 4.dp, bottom = 4.dp)
                            .background(Color.White.copy(alpha = 0.04f), RoundedCornerShape(4.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                        effectiveBlock.isBlockquote -> Modifier
                            .padding(vertical = 4.dp)
                            .drawBehind {
                                drawRect(
                                    color = Color.White.copy(alpha = 0.35f),
                                    topLeft = Offset.Zero,
                                    size = Size(3.dp.toPx(), size.height)
                                )
                            }
                            .padding(start = 14.dp)
                        effectiveBlock.listPrefix != null -> Modifier.padding(start = 14.dp)
                        else -> Modifier
                    }
                )
                .then(
                    if (hasNoteHighlight) {
                        Modifier
                            .drawBehind {
                                drawRect(
                                    color = NOTE_ACCENT_BAR,
                                    topLeft = Offset.Zero,
                                    size = Size(2.5.dp.toPx(), size.height)
                                )
                            }
                            .padding(start = 8.dp)
                    } else {
                        Modifier
                    }
                )

            if (hasLinks) {
                ClickableText(
                    text = annotated,
                    style = paragraphStyle,
                    modifier = blockModifier,
                    onClick = { offset ->
                        val linkAnn = annotated.getStringAnnotations("EPUB_LINK", offset, offset).firstOrNull()
                        if (linkAnn != null) {
                            val label = annotated.text.substring(
                                linkAnn.start.coerceIn(0, annotated.length),
                                linkAnn.end.coerceIn(0, annotated.length)
                            ).trim()
                            onLinkClick(linkAnn.item, label)
                        } else if (blockHighlights.isNotEmpty()) {
                            onTapHighlight(blockHighlights.first(), effectiveBlock.text)
                        } else {
                            onToggleOverlayOrStopScroll()
                        }
                    }
                )
            } else {
                Text(
                    text = annotated,
                    style = paragraphStyle,
                    modifier = blockModifier.combinedClickable(
                        onClick = {
                            if (blockHighlights.isNotEmpty()) {
                                onTapHighlight(blockHighlights.first(), effectiveBlock.text)
                            } else {
                                onToggleOverlayOrStopScroll()
                            }
                        },
                        onLongClick = {
                            onLongPressParagraph(blockIndex, effectiveBlock.text, blockHighlights.firstOrNull())
                        }
                    )
                )
            }
        }

        is EpubBlock.StyledBox -> {
            if (settings.enableHtmlBoxStyling) {
                // Minimalist dark-mode square bordered card: solid #000000, thin #666666 border, white serif
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 10.dp)
                        .background(Color.Black)
                        .border(1.dp, SCENARIO_BORDER_GRAY)
                        .clickable { onToggleOverlayOrStopScroll() }
                        .padding(horizontal = 18.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!block.title.isNullOrBlank()) {
                        val boxTitleText = remember(block.title, compiledReplaceRules) {
                            ReaderTextReplacer.apply(block.title, compiledReplaceRules)
                        }
                        Text(
                            text = boxTitleText,
                            color = Color.White,
                            fontSize = (settings.fontSizeSp + 0.5f).sp,
                            lineHeight = ((settings.fontSizeSp + 0.5f) * 1.35f).sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Serif,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (block.lines.isNotEmpty()) {
                            Spacer(Modifier.height(6.dp))
                        }
                    }
                    block.lines.forEach { ln ->
                        val effLn = remember(ln, compiledReplaceRules) {
                            ReaderTextReplacer.applyToParagraph(ln, compiledReplaceRules)
                        }
                        val lnAnnotated = remember(effLn) {
                            buildParagraphAnnotatedString(effLn, "", emptyList())
                        }
                        val lnHasLinks = effLn.spans.any { !it.linkHref.isNullOrBlank() }
                        val lnStyle = TextStyle(
                            color = Color.White,
                            fontSize = settings.fontSizeSp.sp,
                            lineHeight = (settings.fontSizeSp * settings.lineHeightMultiplier).sp,
                            fontFamily = FontFamily.Serif,
                            textAlign = if (effLn.isCentered) TextAlign.Center else TextAlign.Start
                        )
                        if (lnHasLinks) {
                            ClickableText(
                                text = lnAnnotated,
                                style = lnStyle,
                                modifier = Modifier.fillMaxWidth(),
                                onClick = { off ->
                                    val ann = lnAnnotated.getStringAnnotations("EPUB_LINK", off, off).firstOrNull()
                                    if (ann != null) {
                                        val label = lnAnnotated.text.substring(
                                            ann.start.coerceIn(0, lnAnnotated.length),
                                            ann.end.coerceIn(0, lnAnnotated.length)
                                        ).trim()
                                        onLinkClick(ann.item, label)
                                    } else {
                                        onToggleOverlayOrStopScroll()
                                    }
                                }
                            )
                        } else {
                            Text(
                                text = lnAnnotated,
                                style = lnStyle,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            } else {
                block.lines.forEach { ln ->
                    Text(
                        text = ln.text,
                        color = canvasTextColor,
                        fontSize = settings.fontSizeSp.sp,
                        lineHeight = (settings.fontSizeSp * settings.lineHeightMultiplier).sp,
                        fontFamily = bodyFontFamily,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        is EpubBlock.Table -> {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp)
                    .border(1.dp, Color.White.copy(alpha = 0.35f))
            ) {
                block.rows.forEachIndexed { rIdx, rowCells ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (rIdx == 0) Color.White.copy(alpha = 0.08f) else Color.Transparent)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        rowCells.forEach { cell ->
                            Text(
                                text = cell,
                                color = canvasTextColor,
                                fontSize = (settings.fontSizeSp - 2f).coerceAtLeast(12f).sp,
                                fontWeight = if (rIdx == 0) FontWeight.SemiBold else FontWeight.Normal,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    if (rIdx < block.rows.lastIndex) {
                        HorizontalDivider(color = Color.White.copy(alpha = 0.2f))
                    }
                }
            }
        }

        is EpubBlock.Illustration -> {
            if (block.isIcon) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    AsyncImage(
                        model = File(block.filePath),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .heightIn(max = 88.dp)
                            .widthIn(max = 180.dp)
                    )
                }
            } else {
                AsyncImage(
                    model = File(block.filePath),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 10.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .combinedClickable(
                            onClick = { onOpenIllustration(block.filePath) },
                            onLongClick = { onOpenIllustration(block.filePath) }
                        )
                )
            }
        }

        is EpubBlock.Divider -> {
            HorizontalDivider(
                color = Color.White.copy(alpha = 0.22f),
                modifier = Modifier.padding(vertical = 14.dp, horizontal = 36.dp)
            )
        }
    }
}

fun buildParagraphAnnotatedString(
    block: EpubBlock.Paragraph,
    indentPrefix: String,
    highlights: List<ReaderHighlightEntity>
): AnnotatedString {
    val offsetShift = indentPrefix.length
    val fullText = indentPrefix + block.text
    return buildAnnotatedString {
        append(fullText)
        block.spans.forEach { sp ->
            val s = (sp.start + offsetShift).coerceIn(0, fullText.length)
            val e = (sp.end + offsetShift).coerceIn(s, fullText.length)
            if (e > s) {
                val isLink = !sp.linkHref.isNullOrBlank()
                val textDec = when {
                    (isLink || sp.underline) && sp.strikethrough ->
                        TextDecoration.combine(listOf(TextDecoration.Underline, TextDecoration.LineThrough))
                    isLink || sp.underline -> TextDecoration.Underline
                    sp.strikethrough -> TextDecoration.LineThrough
                    else -> null
                }
                val effectiveScale = when {
                    sp.isSuperscript || sp.isSubscript -> sp.fontSizeScale ?: 0.78f
                    else -> sp.fontSizeScale
                }
                addStyle(
                    SpanStyle(
                        fontStyle = if (sp.italic) FontStyle.Italic else null,
                        fontWeight = if (sp.bold) FontWeight.Bold else null,
                        textDecoration = textDec,
                        fontFamily = if (sp.monospace) FontFamily.Monospace else null,
                        fontSize = if (effectiveScale != null) TextUnit(effectiveScale, TextUnitType.Em) else TextUnit.Unspecified,
                        baselineShift = when {
                            sp.isSuperscript -> BaselineShift.Superscript
                            sp.isSubscript -> BaselineShift.Subscript
                            else -> null
                        },
                        fontFeatureSettings = if (sp.isSmallCaps) "smcp" else null,
                        color = when {
                            isLink -> LINK_NIGHT_BLUE
                            sp.textColorArgb != null -> Color(sp.textColorArgb)
                            else -> Color.Unspecified
                        }
                    ),
                    start = s,
                    end = e
                )
                if (isLink) {
                    addStringAnnotation(
                        tag = "EPUB_LINK",
                        annotation = sp.linkHref!!,
                        start = s,
                        end = e
                    )
                }
            }
        }

        highlights.forEach { hl ->
            val s = (hl.startOffset + offsetShift).coerceIn(0, fullText.length)
            val e = (hl.endOffset + offsetShift).coerceIn(s, fullText.length)
            if (e > s) {
                val hlColor = Color(hl.colorArgb)
                when (hl.style) {
                    "UNDERLINE", "WAVY" -> addStyle(
                        SpanStyle(textDecoration = TextDecoration.Underline, color = hlColor),
                        start = s,
                        end = e
                    )
                    "STRIKE" -> addStyle(
                        SpanStyle(textDecoration = TextDecoration.LineThrough),
                        start = s,
                        end = e
                    )
                    else -> addStyle(
                        SpanStyle(background = hlColor.copy(alpha = 0.42f)),
                        start = s,
                        end = e
                    )
                }
            }
        }
    }
}
