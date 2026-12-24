package org.fb2player.check

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.fb2player.library.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Night = Color(0xFF0E0C0B)
private val Panel = Color(0xFF28231F)
private val Amber = Color(0xFFFFB342)
private val Cream = Color(0xFFFFEEDD)
private val Muted = Color(0xFFCABFB4)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderUi(
    entries: List<LibraryEntry>, lengths: Map<String, Int>, selectedId: String?, document: BookDocument?, offset: Int,
    minutes: Int, remaining: Long, playing: Boolean, prepared: Boolean, connected: Boolean,
    busy: Boolean, speed: Float, sheet: String?, places: List<SavedPlace>, message: String?, english: Boolean,
    onOpen: (String?) -> Unit, onBook: (String) -> Unit, onLibrary: () -> Unit, onPlay: () -> Unit,
    onRemoveBook: (String) -> Unit = {},
    onNavigate: (String, Int, Int) -> Unit, onSheet: (String) -> Unit, onDismiss: () -> Unit,
    onTimer: (Int) -> Unit, onSpeed: (Float) -> Unit, onBookmark: (String) -> Unit,
    onPlace: (SavedPlace) -> Unit, onDelete: (SavedPlace) -> Unit, onInstall: () -> Unit,
    onClearMessage: () -> Unit, onRetry: () -> Unit,
    fontOffset: Int = 0, onFontChange: (Int) -> Unit = {},
    voices: List<org.fb2player.check.audio.GoogleVoices.Choice> = emptyList(), voiceLoading: Boolean = false,
    selectedVoices: Map<String, String?> = emptyMap(), onVoice: (String, String?) -> Unit = { _, _ -> },
    russianVoices: List<org.fb2player.check.audio.SystemRussianVoices.Choice> = emptyList(), russianCatalogMessage: String? = null,
    accentOptions: org.fb2player.check.accent.AccentOptions = org.fb2player.check.accent.AccentOptions(),
    accentDialogVisible: Boolean = false,
    accentProgress: AccentProgressState? = null,
    onAccentOpen: () -> Unit = {},
    onAccentDismiss: () -> Unit = {},
    onAccentOptions: (org.fb2player.check.accent.AccentOptions) -> Unit = {},
    onAccentPick: () -> Unit = {},
    onAccentCancel: () -> Unit = {},
    onOpenSettings: (Int) -> Unit = {},
    settingsContent: (@Composable () -> Unit)? = null
) {
    MaterialTheme(colorScheme = darkColorScheme(primary = Amber, onPrimary = Night, background = Night,
        onBackground = Cream, surface = Panel, onSurface = Cream, secondary = Muted)) {
        BackHandler(enabled = sheet != null || selectedId != null) { if (sheet != null) onDismiss() else onLibrary() }
        Surface(Modifier.fillMaxSize(), color = Night) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 18.dp)) {
                if (selectedId == null) {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
                        item { Text("Книги", Modifier.padding(vertical = 12.dp), fontSize = 32.sp, fontWeight = FontWeight.Bold) }
                        item { Action("Открыть файл", { onOpen(null) }, Modifier.fillMaxWidth(), primary = true, icon = ReaderSymbols.File, enabled = !busy) }
                        item { Action("Книга с ударениями", onAccentOpen, Modifier.fillMaxWidth(), icon = ReaderSymbols.Accent, enabled = !busy && accentProgress == null) }
                        item { Action("Настройки", { onOpenSettings(0) }, Modifier.fillMaxWidth(), icon = Icons.Default.Settings, enabled = !busy) }
                        if (entries.isEmpty()) item { Text("FB2 или ZIP · выберите файл в системном проводнике", color = Muted, fontSize = 14.sp) }
                        if (busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                        item { Text("Недавние", Modifier.padding(top = 16.dp), fontSize = 26.sp, fontWeight = FontWeight.Bold) }
                        if (entries.isEmpty()) item { Text("Откройте первую книгу. Она останется здесь вместе с сохранённым местом.", color = Muted, fontSize = 18.sp) }
                        items(entries, key = { it.id }) { entry ->
                            val dismissState = rememberSwipeToDismissBoxState(
                                confirmValueChange = { value ->
                                    if (value == SwipeToDismissBoxValue.EndToStart) {
                                        onRemoveBook(entry.id)
                                        true
                                    } else false
                                },
                                positionalThreshold = { distance -> distance * 0.5f }
                            )
                            SwipeToDismissBox(
                                state = dismissState,
                                enableDismissFromStartToEnd = false,
                                enableDismissFromEndToStart = true,
                                backgroundContent = {
                                    Box(
                                        Modifier.fillMaxSize()
                                            .background(Color(0xFF7A2622), RoundedCornerShape(16.dp))
                                            .padding(horizontal = 24.dp),
                                        contentAlignment = Alignment.CenterEnd
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Text("Удалить", color = Cream, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                            Icon(Icons.Default.Delete, "Удалить книгу", tint = Cream)
                                        }
                                    }
                                }
                            ) {
                                Surface(onClick = { onBook(entry.id) }, shape = RoundedCornerShape(16.dp), color = Panel) {
                                    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Icon(ReaderSymbols.Book, null, Modifier.size(44.dp), tint = Muted)
                                        Column(Modifier.padding(start = 16.dp).weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text(entry.metadata.title, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                                            Text(entry.metadata.authors.joinToString(), color = Muted, fontSize = 17.sp)
                                            val fileName = entry.sourceName.substringAfterLast('/').substringAfterLast('\\').trim()
                                            if (fileName.isNotEmpty()) {
                                                Text(fileName, color = Muted, fontSize = 14.sp, maxLines = 1,
                                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                            }
                                            val length = lengths[entry.id] ?: 0
                                            if (length > 0) {
                                                val progress = (entry.position.sourceOffset.toFloat() / length).coerceIn(0f, 1f)
                                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.weight(1f).height(7.dp), color = Amber, trackColor = Color(0xFF50473F))
                                                    Text("${(progress * 100).toInt()} %", fontSize = 16.sp)
                                                }
                                            } else Text(if (entry.position.sourceOffset == 0) "Начало книги" else "Сохранённое место", color = Muted, fontSize = 14.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else if (document == null) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                } else {
                    val at = offset.coerceIn(0, document.textLength)
                    val chapter = document.chapters.lastOrNull { at >= it.start && at < it.endExclusive }
                    val chapterIndex = document.chapters.indexOf(chapter)
                    val progress = at.toFloat() / document.textLength.coerceAtLeast(1)
                    val density = LocalDensity.current
                    BoxWithConstraints(Modifier.fillMaxSize()) {
                        val controlLimit = maxHeight * .65f
                        Column(Modifier.fillMaxSize()) {
                            ReadingText(
                                document,
                                at,
                                chapter?.title ?: "Текст книги",
                                Modifier.weight(1f).fillMaxWidth(),
                                fontOffset,
                                onPage = { target -> if (prepared) onNavigate("offset", 0, target) }
                            )
                            // Controls stay below the source viewport. Only on very short screens
                            // can this bounded control area scroll, leaving space for the text.
                            Column(Modifier.fillMaxWidth().heightIn(max = controlLimit).verticalScroll(rememberScrollState())) {
                                val progressStyle = TextStyle(fontSize = 15.sp, lineHeight = 15.sp,
                                    platformStyle = PlatformTextStyle(includeFontPadding = false))
                                Row(Modifier.fillMaxWidth().offset(y = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("${(progress * 100).toInt()} %", style = progressStyle)
                                    Text(if (chapterIndex >= 0) "Глава ${chapterIndex + 1} из ${document.chapters.size}" else "Книга", style = progressStyle)
                                }
                                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().height(6.dp), color = Amber, trackColor = Panel, drawStopIndicator = {})
                                Spacer(Modifier.height(with(density) { 1.toDp() }))
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                    MinuteAction("−1 мин", Modifier.weight(1f), prepared) { onNavigate("minute", -1, 0) }
                                    ChapterArrow(Icons.Default.KeyboardArrowLeft, "Предыдущая глава", prepared) { onNavigate("chapter", -1, 0) }
                                    ChapterAction("Оглавление", Icons.Default.List, Modifier.weight(1.5f), prepared) { onSheet("chapters") }
                                    ChapterArrow(Icons.Default.KeyboardArrowRight, "Следующая глава", prepared) { onNavigate("chapter", 1, 0) }
                                    MinuteAction("+1 мин", Modifier.weight(1f), prepared) { onNavigate("minute", 1, 0) }
                                }
                                Spacer(Modifier.height(8.dp))
                                Action(if (playing) "Пауза" else "Resume", onPlay, Modifier.fillMaxWidth().heightIn(min = 88.dp),
                                    primary = true, icon = if (playing) ReaderSymbols.Pause else Icons.Default.PlayArrow, enabled = connected && (prepared || playing))
                                if (!prepared) Text("Подготовка звука…", color = Muted)
                                Spacer(Modifier.height(8.dp))
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    SettingAction("Скорость", String.format(Locale.GERMAN, "%.1f×", speed), ReaderSymbols.Speed, Modifier.weight(1f)) { onSheet("speed") }
                                    FilledTonalIconButton(onClick = { onOpenSettings(0) }, modifier = Modifier.width(48.dp).height(72.dp),
                                        shape = RoundedCornerShape(12.dp), colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = Panel, contentColor = Cream)) {
                                        Icon(Icons.Default.MoreVert, "Настройки")
                                    }
                                    val seconds = (remaining + 999) / 1000
                                    SettingAction("Сон", "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}", ReaderSymbols.Moon, Modifier.weight(1f)) { onSheet("timer") }
                                }
                                if (remaining == 0L) Text("Таймер истёк. Resume начнёт полный интервал.", color = Muted)
                                Spacer(Modifier.height(8.dp))
                            }
                        }
                    }
                }
            }
        }
        if (settingsContent != null) {
            settingsContent()
        }
        if (sheet != null && sheet != "licenses") {
            ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = Panel, contentWindowInsets = { WindowInsets.safeDrawing }) {
                if (sheet == "chapters") {
                    LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
                        item { SheetTitle("Оглавление") }
                        items(document?.chapters.orEmpty(), key = { it.id }) { chapter ->
                            TextButton(onClick = { onNavigate("offset", 0, chapter.start); onDismiss() }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                                Text(chapter.title, fontSize = 19.sp, modifier = Modifier.fillMaxWidth())
                            }
                        }
                        if (document?.chapters.isNullOrEmpty()) item { Text("В книге нет глав") }
                    }
                } else if (sheet == "places" || sheet == "history") {
                    LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
                        item { SheetTitle(if (sheet == "history") "История переходов" else "Закладки") }
                        if (places.isEmpty()) item { Text("Пока нет записей", fontSize = 18.sp) }
                        items(places, key = { it.id }) { place ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TextButton(onClick = { onPlace(place) }, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) {
                                    Column(Modifier.fillMaxWidth()) {
                                        Text(place.label, fontSize = 19.sp)
                                        Text("${SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()).format(Date(place.createdMs))} · ${place.position.sourceOffset}", color = Muted)
                                    }
                                }
                                IconButton(onClick = { onDelete(place) }) { Icon(Icons.Default.Delete, "Удалить ${place.label}") }
                            }
                        }
                    }
                } else {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    when (sheet) {
                        "voice.ru" -> {
                            SheetTitle("Русский голос")
                            Text("Встроенные Silero", color = Muted)
                            for (voice in ru.kost.ruvoice.RussianVoice.entries) {
                                val selected = (selectedVoices["ru"] ?: "kseniya") == voice.key
                                Action("${voice.displayName}${if (selected) "  ✓" else ""}",
                                    { onVoice("ru", voice.key) }, Modifier.fillMaxWidth(), enabled = connected)
                            }
                            Text("Установленные системные TTS", color = Muted)
                            if (voiceLoading) CircularProgressIndicator()
                            else {
                                if (russianVoices.isEmpty()) Text("Установленных русских TTS голосов не найдено.")
                                val saved = org.fb2player.check.audio.SystemRussianVoice.parse(selectedVoices["ru"])
                                if (saved != null && russianVoices.none { it.selection == saved }) Text("Выбранный голос недоступен: ${saved.engine} · ${saved.name}")
                                for (voice in russianVoices) Action("${voice.label}${if (selectedVoices["ru"] == voice.selection.key) "  ✓" else ""}",
                                    { onVoice("ru", voice.selection.key) }, Modifier.fillMaxWidth(), enabled = connected)
                                if (russianCatalogMessage != null) Text(russianCatalogMessage, color = Muted)
                            }
                            Action("Скачать TTS голос", onInstall, Modifier.fillMaxWidth())
                        }
                        "voice.en", "voice.de" -> {
                            val language = sheet.substringAfter('.')
                            SheetTitle(if (language == "en") "Английский · TTS" else "Немецкий · TTS")
                            Text("Установленные офлайн-голоса", color = Muted)
                            if (voiceLoading) CircularProgressIndicator()
                            else {
                                if (voices.isEmpty()) Text("Установленных голосов нет. Загрузите язык в настройках Google TTS.")
                                for (voice in voices) Action("${voice.label}${if (selectedVoices[language] == voice.name) "  ✓" else ""}",
                                    { onVoice(language, voice.name) }, Modifier.fillMaxWidth())
                                if (language == "en") Action("Автоматический выбор EN${if (selectedVoices[language] == null) "  ✓" else ""}", { onVoice(language, null) }, Modifier.fillMaxWidth())
                                Action("Установить голоса", onInstall, Modifier.fillMaxWidth())
                            }
                        }
                        "timer" -> {
                            SheetTitle("Таймер сна")
                            Text("Остановить чтение через", fontSize = 20.sp)
                            var choice by rememberSaveable(minutes) { mutableIntStateOf(minutes) }
                            for (value in org.fb2player.check.audio.SleepTimer.choices) {
                                OutlinedButton(onClick = { choice = value }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                                    border = BorderStroke(if (choice == value) 2.dp else 1.dp, if (choice == value) Amber else Color.Transparent),
                                    shape = RoundedCornerShape(14.dp)) { Text("$value мин", color = Cream, fontSize = 22.sp, fontWeight = FontWeight.Bold) }
                            }
                            Action("Готово", { onTimer(choice); onDismiss() }, Modifier.fillMaxWidth(), primary = true)
                        }
                        "speed" -> {
                            SheetTitle("Скорость чтения")
                            for (value in 5..20) Action("${String.format(Locale.GERMAN, "%.1f", value / 10f)}×${if (kotlin.math.abs(speed - value / 10f) < .01f) "  ✓" else ""}", { onSpeed(value / 10f); onDismiss() }, Modifier.fillMaxWidth())
                        }
                        "bookmark" -> {
                            SheetTitle("Добавить закладку")
                            var name by rememberSaveable { mutableStateOf("Закладка") }
                            OutlinedTextField(name, { name = it.take(500) }, label = { Text("Название") }, modifier = Modifier.fillMaxWidth())
                            Action("Сохранить", { onBookmark(name.ifBlank { "Закладка" }); onDismiss() }, Modifier.fillMaxWidth(), primary = true)
                        }
                        "menu" -> {
                            SheetTitle("Системное меню")
                            Action("Home", { onDismiss(); onLibrary() }, Modifier.fillMaxWidth(), icon = Icons.Default.Home)
                            if (selectedId != null) {
                                Action("Добавить закладку", { onSheet("bookmark") }, Modifier.fillMaxWidth())
                                Action("Закладки", { onSheet("places") }, Modifier.fillMaxWidth())
                                Action("История переходов", { onSheet("history") }, Modifier.fillMaxWidth())
                                Action("Повторить подготовку звука", { onRetry(); onDismiss() }, Modifier.fillMaxWidth())
                            }
                            Action("Русский голос", { onSheet("voice.ru") }, Modifier.fillMaxWidth())
                            Action("Google TTS: английский", { onSheet("voice.en") }, Modifier.fillMaxWidth())
                            Action("Google TTS: немецкий", { onSheet("voice.de") }, Modifier.fillMaxWidth())
                            Action("Размер текста +1", { onFontChange(1) }, Modifier.fillMaxWidth(), enabled = fontOffset < 19)
                            Action("Размер текста −1", { onFontChange(-1) }, Modifier.fillMaxWidth(), enabled = fontOffset > -9)
                            Text("Размер текста: ${21 + fontOffset} sp · с учётом системного масштаба", color = Muted)
                            Action("Скачать TTS голос", { onInstall(); onDismiss() }, Modifier.fillMaxWidth())
                            Action("Лицензии и атрибуция", { onSheet("licenses") }, Modifier.fillMaxWidth())
                        }
                    }
                }
                }
            }
        }
        if (accentDialogVisible) {
            AccentBookDialog(
                options = accentOptions,
                onOptions = onAccentOptions,
                onDismiss = onAccentDismiss,
                onPickFile = onAccentPick
            )
        }
        if (accentProgress != null) {
            AlertDialog(
                onDismissRequest = {},
                containerColor = Panel,
                title = { Text("Книга с ударениями") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (accentProgress.loading) {
                            LinearProgressIndicator(Modifier.fillMaxWidth(), color = Amber, trackColor = Color(0xFF50473F))
                            Text("Загружаются модели ударений, до полуминуты…", color = Muted)
                        } else {
                            val fraction = if (accentProgress.total > 0) (accentProgress.done.toFloat() / accentProgress.total).coerceIn(0f, 1f) else 0f
                            LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth(), color = Amber, trackColor = Color(0xFF50473F))
                            Text("${accentProgress.percent} % (абзац ${accentProgress.done} из ${accentProgress.total})", color = Cream)
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = onAccentCancel) { Text("Отмена", color = Amber) }
                }
            )
        }
        if (message != null) AlertDialog(onDismissRequest = onClearMessage, title = { Text(if (english) "Английский голос" else "Сообщение") },
            text = { Text(message, Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton(onClick = { if (english) onInstall(); onClearMessage() }) { Text(if (english) "Установить EN-голос" else "Закрыть") } },
            dismissButton = { if (english) TextButton(onClick = onClearMessage) { Text("Закрыть") } })
    }
}

@Composable private fun SheetTitle(text: String) { Text(text, fontSize = 28.sp, fontWeight = FontWeight.Bold) }
@Composable private fun Action(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, primary: Boolean = false, icon: ImageVector? = null, enabled: Boolean = true) {
    Button(onClick = onClick, modifier = modifier.heightIn(min = 56.dp), enabled = enabled, shape = RoundedCornerShape(15.dp),
        colors = ButtonDefaults.buttonColors(containerColor = if (primary) Amber else Panel, contentColor = if (primary) Night else Cream),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp)) {
        if (icon != null) { Icon(icon, null, Modifier.size(if (primary) 32.dp else 25.dp)); Spacer(Modifier.width(10.dp)) }
        Text(label, fontSize = if (primary) 25.sp else 20.sp, fontWeight = if (primary) FontWeight.Bold else FontWeight.Medium)
    }
}
@Composable private fun ChapterAction(label: String, icon: ImageVector, modifier: Modifier, enabled: Boolean, onClick: () -> Unit) {
    FilledTonalButton(onClick = onClick, modifier = modifier.heightIn(min = 64.dp), enabled = enabled, shape = RoundedCornerShape(12.dp),
        contentPadding = PaddingValues(4.dp), colors = ButtonDefaults.filledTonalButtonColors(containerColor = Panel, contentColor = Cream)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, null)
            Text(label, fontSize = 14.sp, maxLines = 1, softWrap = false,
                overflow = androidx.compose.ui.text.style.TextOverflow.Clip)
        }
    }
}

@Composable private fun MinuteAction(label: String, modifier: Modifier, enabled: Boolean, onClick: () -> Unit) {
    FilledTonalButton(onClick = onClick, modifier = modifier.heightIn(min = 64.dp), enabled = enabled,
        shape = RoundedCornerShape(12.dp), contentPadding = PaddingValues(2.dp),
        colors = ButtonDefaults.filledTonalButtonColors(containerColor = Panel, contentColor = Cream)) {
        Text(label, fontSize = 16.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
    }
}

@Composable private fun ChapterArrow(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    FilledTonalIconButton(onClick = onClick, modifier = Modifier.width(48.dp).height(64.dp), enabled = enabled,
        shape = RoundedCornerShape(12.dp), colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = Panel, contentColor = Cream)) {
        Icon(icon, label)
    }
}

@Composable private fun SettingAction(label: String, value: String, icon: ImageVector, modifier: Modifier, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = modifier.heightIn(min = 72.dp), shape = RoundedCornerShape(15.dp),
        contentPadding = PaddingValues(8.dp), colors = ButtonDefaults.buttonColors(containerColor = Panel, contentColor = Cream)) {
        if (LocalDensity.current.fontScale <= 1.2f) {
            Icon(icon, null, Modifier.size(24.dp)); Spacer(Modifier.width(6.dp))
        }
        Text("$label\n$value", fontSize = 18.sp, lineHeight = 24.sp)
    }
}

/** Only the six product-specific vectors; avoid packaging the full icon catalog. */
private object ReaderSymbols {
    private fun symbol(name: String, data: String) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        .addPath(PathParser().parsePathString(data).toNodes(), fill = SolidColor(Color.Black)).build()
    val File = symbol("File", "M5,2 L14,2 L20,8 L20,22 L5,22 Z M7,4 L7,20 L18,20 L18,10 L12,10 L12,4 Z M14,5 L14,8 L17,8 Z")
    val Folder = symbol("Folder", "M2,4 L10,4 L12,6 L22,6 L22,21 L2,21 Z M4,6 L4,19 L20,19 L20,8 L11,8 L9,6 Z")
    val Book = symbol("Book", "M2,4 Q7,2 12,5 Q17,2 22,4 L22,21 Q17,19 12,22 Q7,19 2,21 Z M4,6 L4,18 Q7,17 11,19 L11,7 Q7,5 4,6 Z M13,7 L13,19 Q17,17 20,18 L20,6 Q17,5 13,7 Z")
    val Pause = symbol("Pause", "M6,3 L10,3 L10,21 L6,21 Z M14,3 L18,3 L18,21 L14,21 Z")
    val Speed = symbol("Speed", "M3,20 A10,10 0,1 1,21 20 L19,19 A8,8 0,1 0,5 19 Z M11,13 L19,6 L14,16 Q11,19 10,16 Q9,14 11,13 Z")
    val Moon = symbol("Moon", "M20,15 A9,9 0,0 1,9 3 A9,9 0,1 0,20 15 Z")
    val Accent = symbol("Accent", "M12,3 L14.5,8 L12.5,8 L10.5,3 Z M7,20 L11,10 L13,10 L17,20 L15,20 L13.8,17 L10.2,17 L9,20 Z M10.9,15 L13.1,15 L12,12 Z")
}

data class AccentProgressState(val loading: Boolean = true, val done: Int = 0, val total: Int = 0, val percent: Int = 0)

@Composable
private fun AccentBookDialog(
    options: org.fb2player.check.accent.AccentOptions,
    onOptions: (org.fb2player.check.accent.AccentOptions) -> Unit,
    onDismiss: () -> Unit,
    onPickFile: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Panel,
        title = { Text("Книга с ударениями") },
        text = {
            Column(
                Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    OutlinedButton(onClick = onDismiss, shape = RoundedCornerShape(20.dp)) {
                        Text("Отмена", color = Cream)
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = onPickFile,
                        shape = RoundedCornerShape(20.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Amber, contentColor = Night)
                    ) {
                        Text("Выбрать файл", fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(Modifier.height(8.dp))
                RadioOption("Знак над буквой (а́)", !options.plusSign) {
                    onOptions(options.copy(plusSign = false))
                }
                RadioOption("Плюс перед гласной (+а)", options.plusSign) {
                    onOptions(options.copy(plusSign = true))
                }
                CheckOption("Твёрдое «э» в заимствованиях (кафэ)", options.hardE) {
                    onOptions(options.copy(hardE = it))
                }
                CheckOption("Раскрывать аббревиатуры (КП → Ка пэ)", options.expandAbbr) {
                    onOptions(options.copy(expandAbbr = it))
                }
                CheckOption("Ударения только в омографах (за́мок, замо́к)", options.homographsOnly) {
                    onOptions(options.copy(homographsOnly = it))
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp), color = Color(0xFF50473F))
                Text(
                    "Для прослушивания в FB2Player книгу заранее размечать не нужно: ударения ставятся автоматически при чтении вслух, а в размеченной книге могут быть ошибки. Эта выгрузка — для сторонних программ.",
                    color = Cream,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "Книга (txt, fb2, fb2.zip, epub) обрабатывается тем же конвейером ударений, что и при чтении вслух. Результат всегда сохраняется в архив fb2.zip. У fb2 сохраняются вёрстка, сноски и обложка, txt и epub собираются в простой fb2 по абзацам.",
                    color = Muted,
                    fontSize = 13.sp
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "В словах ставятся ударения, а написание остаётся книжным. В односложных словах знака нет. С галочкой «только в омографах» знак остаётся лишь там, где ударение зависит от смысла («за́мок» и «замо́к»); «ё» и раскрытые числа остаются везде.\n\nБольшая книга считается долго, экран на это время не гаснет, обработку можно прервать.",
                    color = Muted,
                    fontSize = 13.sp
                )
            }
        },
        confirmButton = {}
    )
}

@Composable
private fun RadioOption(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onClick, colors = RadioButtonDefaults.colors(selectedColor = Amber, unselectedColor = Muted))
        Spacer(Modifier.width(8.dp))
        Text(label, color = Cream, fontSize = 15.sp)
    }
}

@Composable
private fun CheckOption(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onCheckedChange(!checked) }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(checked = checked, onCheckedChange = onCheckedChange, colors = CheckboxDefaults.colors(checkedColor = Amber, checkmarkColor = Night, uncheckedColor = Muted))
        Spacer(Modifier.width(8.dp))
        Text(label, color = Cream, fontSize = 15.sp)
    }
}
