package org.fb2player.check

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.fb2player.library.BookDocument
import kotlin.math.ceil

/** Metadata scrolls away; only a measured, stationary screen of source text is laid out. */
@Composable
@OptIn(ExperimentalComposeUiApi::class)
internal fun ReadingText(document: BookDocument, offset: Int, chapter: String, modifier: Modifier = Modifier, fontOffset: Int = 0) {
    val at = offset.coerceIn(0, document.textLength)
    var windowStart by remember(document) {
        mutableIntStateOf(document.paragraphs[ReaderTextWindow.paragraphIndex(document, at)].start)
    }
    val candidate = remember(document, windowStart) { ReaderTextWindow.slice(document, windowStart) }
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val style = TextStyle(fontSize = (21 + fontOffset).sp, lineHeight = (29 + fontOffset).sp, letterSpacing = 0.sp,
        platformStyle = PlatformTextStyle(includeFontPadding = false), color = Color(0xFFFFEEDD))
    BoxWithConstraints(modifier.clipToBounds()) {
        val widthPx = with(density) { maxWidth.roundToPx() }.coerceAtLeast(1)
        val heightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
        val lineHeightPx = with(density) { (29 + fontOffset).sp.toPx() }
        val lineLimit = (ceil(heightPx / lineHeightPx).toInt() + 1).coerceAtLeast(1)
        val measured = remember(candidate, widthPx, heightPx, density.fontScale, density.density, fontOffset) {
            measurer.measure(candidate.text, style, maxLines = lineLimit, constraints = Constraints(maxWidth = widthPx))
        }
        val lastLine = measured.getLineForVerticalPosition(heightPx - 1).coerceIn(0, measured.lineCount - 1)
        val end = measured.getLineEnd(lastLine)
        val shown = candidate.text.take(end)
        val bottomStart = candidate.start + measured.getLineStart(lastLine)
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
        val cursor = (at - candidate.start).coerceIn(0, shown.length)
        var highlightEnd = (cursor + 70).coerceAtMost(shown.length)
        if (highlightEnd in 1 until shown.length && shown[highlightEnd].isLowSurrogate() && shown[highlightEnd - 1].isHighSurrogate()) highlightEnd--
        Column(Modifier.fillMaxSize().verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
