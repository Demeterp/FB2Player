package org.fb2player.check

import android.content.Intent
import android.graphics.Rect
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.fb2player.library.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class ReaderUiTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private fun main(action: () -> Unit) = instrumentation.runOnMainSync(action)
    private fun find(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        fun walk(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            if (predicate(node)) return node
            for (index in 0 until node.childCount) { node.getChild(index)?.let { walk(it)?.let { found -> return found } } }
            return null
        }
        return instrumentation.uiAutomation.rootInActiveWindow?.let { walk(it) }
    }
    private fun awaitNode(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo {
        val deadline = SystemClock.elapsedRealtime() + 10000
        while (SystemClock.elapsedRealtime() < deadline) {
            find(predicate)?.let { return it }
            Thread.sleep(100)
        }
        error("Reader UI node not found")
    }
    private fun source() = awaitNode { it.viewIdResourceName == "reader-source" && !it.text.isNullOrEmpty() }
    private fun text(value: String) = awaitNode { it.text?.toString() == value }
    private fun buttonBounds(node: AccessibilityNodeInfo): Rect {
        var parent = node
        while (!parent.isClickable) parent = parent.parent ?: error("Missing button parent")
        return Rect().also { parent.getBoundsInScreen(it) }
    }
    private fun capture(name: String) {
        val dir = File(instrumentation.targetContext.cacheDir, "ui-check").apply { mkdirs() }
        instrumentation.uiAutomation.takeScreenshot()?.let { bitmap ->
            File(dir, "$name.png").outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
    }

    @Test fun compactControlsAndMeasuredStationarySourceWindow() {
        // The preceding audio regression explicitly turns the screen off. Wait for
        // wake-up to finish, then keep only this test Activity awake during layout.
        instrumentation.uiAutomation.executeShellCommand("input keyevent 224").let {
            android.os.ParcelFileDescriptor.AutoCloseInputStream(it).use { stream -> stream.readBytes() }
        }
        val first = "Начальный абзац."
        val next = (0..1000).joinToString(" ") { "слово$it" }
        val doc = BookDocument(BookMetadata("WINDOW TEST TITLE", listOf("Test Author"), "ru"),
            listOf(Chapter("chapter", null, "Глава теста", 0, first.length + next.length + 1)),
            listOf(Paragraph("chapter", 0, first), Paragraph("chapter", first.length + 1, next)))
        val cursor = mutableIntStateOf(0)
        val sheet = mutableStateOf<String?>(null)
        val fontOffset = mutableIntStateOf(0)
        val fontScale = mutableStateOf(1f)
        var homes = 0
        val activity = instrumentation.startActivitySync(Intent(instrumentation.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        try {
            main { activity.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
            main { activity.setContent {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale.value)) {
                ReaderUi(emptyList(), emptyMap(), "ui-test", doc, cursor.intValue, 15, 900000, false, true, true, false,
                    1f, sheet.value, emptyList(), null, false,
                    onOpen = {}, onBook = {}, onLibrary = { homes++ }, onPlay = {}, onNavigate = { _, _, _ -> },
                    onSheet = { sheet.value = it }, onDismiss = { sheet.value = null }, onTimer = {}, onSpeed = {},
                    onBookmark = {}, onPlace = {}, onDelete = {}, onInstall = {}, onClearMessage = {}, onRetry = {}, fontOffset = fontOffset.intValue, onFontChange = { fontOffset.intValue += it })
                }
            } }
            // TextMeasurer publishes the filled preview after the first viewport layout.
            val initial = awaitNode { it.viewIdResourceName == "reader-source" &&
                it.text?.toString()?.contains("слово0") == true }.text.toString()
            assertTrue("Preview must continue into the following paragraph", initial.contains("слово0"))
            assertTrue(initial.length < next.length)
            Thread.sleep(300) // final max-scroll adjustment happens after the first layout
            val before = Rect().also { source().getBoundsInScreen(it) }
            val buttons = listOf(buttonBounds(text("−1 мин")), buttonBounds(awaitNode { it.contentDescription?.toString() == "Предыдущая глава" }),
                buttonBounds(text("Оглавление")), buttonBounds(awaitNode { it.contentDescription?.toString() == "Следующая глава" }), buttonBounds(text("+1 мин")))
            assertEquals(1, buttons.map { it.top }.distinct().size)
            assertEquals(buttons.map { it.left }.sorted(), buttons.map { it.left })
            main { fontScale.value = 1.5f }
            Thread.sleep(350)
            val scaledCaption = text("Оглавление")
            val captionBounds = Rect().also { scaledCaption.getBoundsInScreen(it) }
            val scaledButton = buttonBounds(scaledCaption)
            assertEquals("Clipped caption must not grow the button", buttons[2].height(), scaledButton.height())
            assertTrue("Caption stays on one line", captionBounds.height() < scaledButton.height() / 2)
            main { fontScale.value = 1f }
            Thread.sleep(350)
            assertNull(find { it.contentDescription?.toString() == "К библиотеке" })
            capture("window-before")
            main { cursor.intValue = initial.length / 3 }
            Thread.sleep(350)
            assertEquals("Highlight movement must not replace the source window", initial, source().text.toString())
            assertEquals(before, Rect().also { source().getBoundsInScreen(it) })
            capture("window-middle")
            main { cursor.intValue = initial.length - 1 }
            val deadline = SystemClock.elapsedRealtime() + 5000
            while (source().text.toString() == initial && SystemClock.elapsedRealtime() < deadline) Thread.sleep(100)
            val replacement = source().text.toString()
            assertNotEquals(initial, replacement)
            val fullSource = "$first\n$next"
            val normalizedReplacement = replacement.replace("-\n", "").replace('\n', ' ')
            val expected = fullSource.substring(cursor.intValue).trimStart().take(30)
            assertTrue("Expected prefix='$expected' but got='${normalizedReplacement.take(40)}' (cursor=${cursor.intValue}, initialLen=${initial.length})",
                normalizedReplacement.startsWith(expected))
            assertTrue(replacement.length > 50)
            Thread.sleep(200)
            capture("window-after")
            main { cursor.intValue = 0 }
            Thread.sleep(350)
            assertEquals(initial, source().text.toString())
            // Reflow for a user font change uses the same service cursor.
            main { fontOffset.intValue = 10 }
            Thread.sleep(350)
            assertTrue(source().text.toString().length < initial.length)
            assertEquals(0, cursor.intValue)
            main { fontOffset.intValue = 0 }
            Thread.sleep(350)
            assertEquals(initial, source().text.toString())
            val menu = awaitNode { it.contentDescription?.toString() == "Меню" }
            var menuButton = menu
            while (!menuButton.isClickable) menuButton = menuButton.parent
            menuButton.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            text("Home").let { var node = it; while (!node.isClickable) node = node.parent; node.performAction(AccessibilityNodeInfo.ACTION_CLICK) }
            Thread.sleep(350)
            assertEquals(1, homes)
            instrumentation.uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
            Thread.sleep(350)
            assertEquals("Hardware Back keeps the library action", 2, homes)
        } finally { main { activity.finish() } }
    }

    @Test fun hyphenationRendersLongRussianWords() {
        instrumentation.uiAutomation.executeShellCommand("input keyevent 224").let {
            android.os.ParcelFileDescriptor.AutoCloseInputStream(it).use { stream -> stream.readBytes() }
        }
        val text = "В книге встречаются длинные слова: достопримечательность, высококвалифицированный специалист, " +
            "электропромышленность, человеконенавистнический, сельскохозяйственный, самосовершенствование, " +
            "неудовлетворительный, интернационализация, железнодорожный и рентгеноэлектрокардиографический. " +
            "Система переносов должна разбивать длинные слова там, где в конце строки остаётся слишком много пустого места."
        val doc = BookDocument(
            BookMetadata("Проверка переносов", listOf("Тест"), "ru"),
            listOf(Chapter("ch1", null, "Глава 1", 0, text.length)),
            listOf(Paragraph("ch1", 0, text))
        )
        val activity = instrumentation.startActivitySync(
            Intent(instrumentation.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ) as MainActivity
        try {
            main {
                activity.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                activity.setContent {
                    ReaderUi(
                        emptyList(), emptyMap(), "hyph-test", doc, 0, 15, 900000, false, true, true, false,
                        1f, null, emptyList(), null, false,
                        onOpen = {}, onBook = {}, onLibrary = {}, onPlay = {}, onNavigate = { _, _, _ -> },
                        onSheet = {}, onDismiss = {}, onTimer = {}, onSpeed = {},
                        onBookmark = {}, onPlace = {}, onDelete = {}, onInstall = {}, onClearMessage = {}, onRetry = {}
                    )
                }
            }
            awaitNode { it.viewIdResourceName == "reader-source" && it.text?.toString()?.contains("досто") == true }
            Thread.sleep(400)
            capture("hyphenation-check")
        } finally { main { activity.finish() } }
    }
}
