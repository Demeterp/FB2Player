package org.fb2player.check

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.fb2player.library.BookDocument
import kotlin.math.ceil

/** Metadata scrolls away; only a measured, stationary screen of source text is laid out. */
@Composable
@OptIn(ExperimentalComposeUiApi::class)
internal fun ReadingText(
    document: BookDocument,
    offset: Int,
    chapter: String,
    modifier: Modifier = Modifier,
    fontOffset: Int = 0,
    onPage: (Int) -> Unit = {}
) {
    val context = LocalContext.current
    val hyphenator = remember(context) { RussianHyphenator.loadFromAssets(context) }
    val at = offset.coerceIn(0, document.textLength)
    var windowStart by remember(document) {
        mutableIntStateOf(document.paragraphs[ReaderTextWindow.paragraphIndex(document, at)].start)
    }
    val candidate = remember(document, windowStart) { ReaderTextWindow.slice(document, windowStart) }
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val style = TextStyle(
        fontSize = (21 + fontOffset).sp,
        lineHeight = (29 + fontOffset).sp,
        letterSpacing = 0.sp,
        platformStyle = PlatformTextStyle(includeFontPadding = false),
        color = Color(0xFFFFEEDD),
        hyphens = Hyphens.None,
        lineBreak = LineBreak.Simple
    )
    BoxWithConstraints(modifier.clipToBounds()) {
        val widthPx = with(density) { maxWidth.roundToPx() }.coerceAtLeast(1)
        val heightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
        val lineHeightPx = with(density) { (29 + fontOffset).sp.toPx() }
        val lineLimit = (ceil(heightPx / lineHeightPx).toInt() + 1).coerceAtLeast(1)
        val formatted = remember(candidate, widthPx, lineLimit, density.fontScale, density.density, fontOffset, hyphenator) {
            val fiveSpacesWidth = measurer.measure("     ", style).size.width.toFloat()
            HyphenatedText.format(
                source = candidate.text,
                widthPx = widthPx,
                maxLines = lineLimit,
                thresholdPx = fiveSpacesWidth,
                hyphenator = hyphenator,
                measureWidth = { s -> measurer.measure(s, style, softWrap = false, maxLines = 1).size.width.toFloat() }
            )
        }
        val measured = remember(formatted, widthPx, heightPx, density.fontScale, density.density, fontOffset) {
            measurer.measure(formatted.display, style, maxLines = lineLimit, constraints = Constraints(maxWidth = widthPx))
        }
        val lastLine = measured.getLineForVerticalPosition(heightPx - 1).coerceIn(0, measured.lineCount - 1)
        val displayEnd = measured.getLineEnd(lastLine)
        val end = formatted.toOrig(displayEnd)
        val shown = formatted.display.take(displayEnd)
        val bottomStart = candidate.start + formatted.toOrig(measured.getLineStart(lastLine))
        val currentEnd by rememberUpdatedState(end)
        val currentStart by rememberUpdatedState(candidate.start)
        val currentOnPage by rememberUpdatedState(onPage)
        LaunchedEffect(at, candidate.start, end, bottomStart) {
            val next = ReaderTextWindow.nextStart(candidate.start, candidate.start + end, bottomStart, at, document.textLength)
            if (next != windowStart) windowStart = next
        }
        val scroll = rememberScrollState()
        // maxValue arrives after layout. Recheck it rather than trusting a height estimate.
        // Highlight changes alone do not scroll or replace the underlying source text.
        LaunchedEffect(candidate.start, shown, widthPx, heightPx, density.fontScale, fontOffset, scroll.maxValue) {
            scroll.scrollTo(scroll.maxValue)
        }
        val origCursor = (at - candidate.start).coerceIn(0, end)
        var origHighlightEnd = (origCursor + 70).coerceAtMost(end)
        if (origHighlightEnd in 1 until candidate.text.length &&
            candidate.text[origHighlightEnd].isLowSurrogate() &&
            candidate.text[origHighlightEnd - 1].isHighSurrogate()
        ) origHighlightEnd--
        val cursor = formatted.toDisplay(origCursor).coerceIn(0, shown.length)
        val highlightEnd = formatted.toDisplay(origHighlightEnd).coerceIn(cursor, shown.length)
        Column(
            Modifier.fillMaxSize()
                .pointerInput(document) {
                    detectTapGestures { pos ->
                        val third = size.width / 3f
                        val pageChars = currentEnd.coerceAtLeast(1)
                        val start = currentStart
                        if (pos.x < third) {
                            val target = ReaderTextWindow.previousStart(document, start, pageChars)
                            if (target != start) {
                                windowStart = target
                                currentOnPage(target)
                            }
                        } else if (pos.x > third * 2f) {
                            val target = ReaderTextWindow.forwardStart(document, start, pageChars)
                            if (target != start) {
                                windowStart = target
                                currentOnPage(target)
                            }
                        }
                    }
                }
                .verticalScroll(scroll),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(document.metadata.title, fontSize = 25.sp, fontWeight = FontWeight.Bold)
            if (document.metadata.authors.isNotEmpty()) Text(document.metadata.authors.joinToString(), color = Color(0xFFCABFB4), fontSize = 18.sp)
            Text(chapter, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Text(buildAnnotatedString {
                append(shown.take(cursor))
                withStyle(SpanStyle(background = Color(0xFF5C421E))) { append(shown.substring(cursor, highlightEnd)) }
                append(shown.drop(highlightEnd))
            }, Modifier.fillMaxWidth().semantics { testTagsAsResourceId = true }.testTag("reader-source"), style = style)
        }
    }
}
