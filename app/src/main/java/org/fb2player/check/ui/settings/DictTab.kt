package org.fb2player.check.ui.settings

import android.text.Html
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.fb2player.check.settings.DictLines
import org.fb2player.check.settings.Dicts
import org.fb2player.check.settings.RuVoicePrefs
import ru.kost.ruvoice.text.Replacements
import java.io.File

private data class DictEntryRow(
    val file: File,
    val listName: String,
    val lineIndex: Int,
    val rawLine: String,
    val primary: String,
    val secondary: String,
    val isRegex: Boolean = false
)

@Composable
fun DictTab(
    kind: Dicts.Kind,
    prefs: RuVoicePrefs,
    version: Int,
    snackbarHostState: SnackbarHostState,
    onPreview: (String) -> Unit,
    onImport: () -> Unit,
    onExport: (String) -> Unit,
    onChanged: () -> Unit,
    onMessage: (String) -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var reloadKey by remember { mutableIntStateOf(0) }
    var files by remember { mutableStateOf<List<File>>(emptyList()) }
    var currentFile by remember { mutableStateOf<File?>(null) }
    var offSet by remember { mutableStateOf(prefs.off(kind)) }
    var searchScope by remember { mutableStateOf(prefs.searchScope(kind)) }
    var query by remember { mutableStateOf("") }
    var rows by remember { mutableStateOf<List<DictEntryRow>>(emptyList()) }
    var totalCount by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }

    var listDropdown by remember { mutableStateOf(false) }
    var listMenu by remember { mutableStateOf(false) }
    var scopeMenu by remember { mutableStateOf(false) }

    var showNewDialog by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showDeleteListDialog by remember { mutableStateOf(false) }
    var showHelpDialog by remember { mutableStateOf(false) }
    var showRegexHelp by remember { mutableStateOf(false) }
    var editRow by remember { mutableStateOf<DictEntryRow?>(null) }
    var addDialogOpen by remember { mutableStateOf(false) }

    val curName = currentFile?.let { Dicts.name(it) } ?: Dicts.MAIN
    val isSystem = Dicts.isSystem(curName)
    val isRemoved = curName == Dicts.REMOVED

    LaunchedEffect(kind, version, reloadKey, query, searchScope) {
        loading = true
        val data = withContext(Dispatchers.IO) {
            prefs.ensureSystemDicts()
            val allFiles = prefs.dictFiles(kind)
            val cur = prefs.current(kind)
            val targetFiles = if (query.isBlank() || searchScope == Dicts.Scope.CURRENT) {
                listOf(cur)
            } else {
                allFiles.filter { searchScope.covers(Dicts.name(it)) }
            }
            val q = query.trim().lowercase()
            val out = ArrayList<DictEntryRow>(256)
            var count = 0
            for (f in targetFiles) {
                val lname = Dicts.name(f)
                val lines = runCatching { f.readLines(Charsets.UTF_8) }.getOrDefault(emptyList())
                for ((idx, line) in lines.withIndex()) {
                    if (kind == Dicts.Kind.STRESS) {
                        val (w, v) = DictLines.parseStress(line) ?: continue
                        count++
                        if (q.isNotEmpty() && !w.lowercase().contains(q) && !v.lowercase().contains(q)) continue
                        if (out.size < 300) {
                            out += DictEntryRow(f, lname, idx, line, DictLines.accentDisplay(v), w)
                        }
                    } else {
                        val (k, v, isRe) = DictLines.parseReplace(line) ?: continue
                        count++
                        if (q.isNotEmpty() && !k.lowercase().contains(q) && !v.lowercase().contains(q)) continue
                        if (out.size < 300) {
                            val sec = if (v.isEmpty() || v == "{skip}") "→ пропустить" else "→ $v"
                            out += DictEntryRow(f, lname, idx, line, k, sec, isRe)
                        }
                    }
                }
            }
            Triple(allFiles, cur, out to count)
        }
        files = data.first
        currentFile = data.second
        rows = data.third.first
        totalCount = data.third.second
        offSet = prefs.off(kind)
        loading = false
    }

    fun saveFileLines(file: File, updater: (MutableList<String>) -> Unit) {
        scope.launch {
            withContext(Dispatchers.IO) {
                val lines = runCatching { file.readLines(Charsets.UTF_8).toMutableList() }.getOrDefault(mutableListOf())
                updater(lines)
                file.parentFile?.mkdirs()
                file.writeText(lines.joinToString("") { "$it\n" }, Charsets.UTF_8)
                prefs.bumpDictVersion()
            }
            reloadKey++
            onChanged()
        }
    }

    fun deleteRow(row: DictEntryRow) {
        scope.launch {
            if (row.listName == Dicts.SYSTEM) {
                withContext(Dispatchers.IO) {
                    Dicts.addRemoved(ctx.filesDir, kind, row.rawLine)
                    Dicts.rebuildSystem(ctx.filesDir, kind)
                    prefs.bumpDictVersion()
                }
                reloadKey++
                onChanged()
                val res = snackbarHostState.showSnackbar("Отключено из «Системный»", actionLabel = "Отменить", duration = SnackbarDuration.Short)
                if (res == SnackbarResult.ActionPerformed) {
                    withContext(Dispatchers.IO) {
                        Dicts.dropRemoved(ctx.filesDir, kind, row.rawLine)
                        Dicts.rebuildSystem(ctx.filesDir, kind)
                        prefs.bumpDictVersion()
                    }
                    reloadKey++
                    onChanged()
                }
            } else if (row.listName == Dicts.REMOVED) {
                withContext(Dispatchers.IO) {
                    Dicts.dropRemoved(ctx.filesDir, kind, row.rawLine)
                    Dicts.rebuildSystem(ctx.filesDir, kind)
                    prefs.bumpDictVersion()
                }
                reloadKey++
                onChanged()
                snackbarHostState.showSnackbar("Возвращено в «Системный»", duration = SnackbarDuration.Short)
            } else {
                val backup = row.rawLine
                val idx = row.lineIndex
                withContext(Dispatchers.IO) {
                    val lines = row.file.readLines(Charsets.UTF_8).toMutableList()
                    if (idx in lines.indices) {
                        lines.removeAt(idx)
                        row.file.writeText(lines.joinToString("") { "$it\n" }, Charsets.UTF_8)
                        prefs.bumpDictVersion()
                    }
                }
                reloadKey++
                onChanged()
                val res = snackbarHostState.showSnackbar("Удалено", actionLabel = "Отменить", duration = SnackbarDuration.Short)
                if (res == SnackbarResult.ActionPerformed) {
                    saveFileLines(row.file) { lines ->
                        lines.add(idx.coerceIn(0, lines.size), backup)
                    }
                }
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(Modifier.weight(1f)) {
                    OutlinedButton(
                        onClick = { listDropdown = true },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, SettingsPalette.Divider)
                    ) {
                        Text(
                            curName + if (curName in offSet) " (выкл.)" else "",
                            color = SettingsPalette.Cream,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text("▼", color = SettingsPalette.Muted, fontSize = 11.sp)
                    }
                    DropdownMenu(
                        expanded = listDropdown,
                        onDismissRequest = { listDropdown = false },
                        containerColor = SettingsPalette.Panel
                    ) {
                        for (f in files) {
                            val name = Dicts.name(f)
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        name + if (name in offSet) " (выкл.)" else "",
                                        color = if (name == curName) SettingsPalette.Amber else SettingsPalette.Cream
                                    )
                                },
                                onClick = {
                                    listDropdown = false
                                    prefs.setCurrent(kind, name)
                                    reloadKey++
                                }
                            )
                        }
                    }
                }

                Box {
                    IconButton(onClick = { listMenu = true }) {
                        Icon(Icons.Default.MoreVert, "Действия со списком", tint = SettingsPalette.Cream)
                    }
                    DropdownMenu(
                        expanded = listMenu,
                        onDismissRequest = { listMenu = false },
                        containerColor = SettingsPalette.Panel
                    ) {
                        DropdownMenuItem(
                            text = { Text("Новый список…", color = SettingsPalette.Cream) },
                            onClick = { listMenu = false; showNewDialog = true }
                        )
                        if (!isSystem) {
                            DropdownMenuItem(
                                text = { Text("Переименовать…", color = SettingsPalette.Cream) },
                                onClick = { listMenu = false; showRenameDialog = true }
                            )
                            DropdownMenuItem(
                                text = { Text("Удалить список…", color = SettingsPalette.Danger) },
                                onClick = { listMenu = false; showDeleteListDialog = true }
                            )
                        }
                        HorizontalDivider(color = SettingsPalette.Divider)
                        DropdownMenuItem(
                            text = { Text("Импорт UTF-8…", color = SettingsPalette.Cream) },
                            onClick = { listMenu = false; onImport() }
                        )
                        DropdownMenuItem(
                            text = { Text("Экспорт UTF-8…", color = SettingsPalette.Cream) },
                            onClick = { listMenu = false; onExport(curName) }
                        )
                    }
                }

                if (!isRemoved) {
                    val enabled = curName !in offSet
                    Switch(
                        checked = enabled,
                        onCheckedChange = { on ->
                            val next = if (on) offSet - curName else offSet + curName
                            prefs.setOff(kind, next)
                            offSet = next
                            prefs.bumpDictVersion()
                            onChanged()
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = SettingsPalette.Night,
                            checkedTrackColor = SettingsPalette.Amber
                        )
                    )
                }
            }

            Row(
                Modifier.fillMaxWidth().padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                TextButton(onClick = { showHelpDialog = true }, contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)) {
                    Text("Справка", color = SettingsPalette.Amber, fontSize = 13.sp)
                }
                Text(
                    if (totalCount > rows.size) "Показано ${rows.size} из $totalCount" else "Записей: $totalCount",
                    color = SettingsPalette.Muted,
                    fontSize = 12.sp
                )
            }

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Default.Search, null, tint = SettingsPalette.Muted) },
                    placeholder = { Text("Поиск (${scopeLabel(searchScope)})", color = SettingsPalette.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = SettingsPalette.Amber,
                        unfocusedBorderColor = SettingsPalette.Divider,
                        focusedTextColor = SettingsPalette.Cream,
                        unfocusedTextColor = SettingsPalette.Cream
                    )
                )
                Box {
                    OutlinedButton(
                        onClick = { scopeMenu = true },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 14.dp),
                        border = BorderStroke(1.dp, SettingsPalette.Divider)
                    ) { Text("Обл.", color = SettingsPalette.Cream, fontSize = 13.sp) }
                    DropdownMenu(
                        expanded = scopeMenu,
                        onDismissRequest = { scopeMenu = false },
                        containerColor = SettingsPalette.Panel
                    ) {
                        for (sc in Dicts.Scope.entries) {
                            DropdownMenuItem(
                                text = { Text(scopeLabel(sc), color = if (sc == searchScope) SettingsPalette.Amber else SettingsPalette.Cream) },
                                onClick = {
                                    scopeMenu = false
                                    searchScope = sc
                                    prefs.setSearchScope(kind, sc)
                                }
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            if (loading) {
                LinearProgressIndicator(Modifier.fillMaxWidth(), color = SettingsPalette.Amber, trackColor = SettingsPalette.Panel)
            } else if (rows.isEmpty()) {
                Text(
                    if (isRemoved) "Здесь появятся строки, отключённые из «Системный»."
                    else if (query.isNotBlank()) "Ничего не найдено."
                    else "Список пуст. Нажмите «+», чтобы добавить запись.",
                    color = SettingsPalette.Muted,
                    modifier = Modifier.padding(vertical = 24.dp)
                )
            } else {
                LazyColumn(
                    Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    contentPadding = PaddingValues(bottom = 84.dp)
                ) {
                    itemsIndexed(rows, key = { idx, r -> "${r.file.path}:${r.lineIndex}:$idx" }) { _, row ->
                        Surface(
                            onClick = {
                                if (!Dicts.isSystem(row.listName)) editRow = row
                            },
                            color = SettingsPalette.Panel,
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(
                                            row.primary,
                                            color = SettingsPalette.Cream,
                                            fontSize = 16.sp,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (row.isRegex) {
                                            Text("regex", color = SettingsPalette.Amber, fontSize = 11.sp)
                                        }
                                    }
                                    val sub = buildString {
                                        append(row.secondary)
                                        if (query.isNotBlank() && searchScope != Dicts.Scope.CURRENT) {
                                            append(" · ").append(row.listName)
                                        }
                                    }
                                    Text(sub, color = SettingsPalette.Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                if (kind == Dicts.Kind.STRESS) {
                                    IconButton(onClick = {
                                        val stressWord = DictLines.parseStress(row.rawLine)?.second ?: row.primary
                                        onPreview(DictLines.accentDisplay(stressWord))
                                    }) {
                                        Icon(Icons.Default.PlayArrow, "Прослушать", tint = SettingsPalette.Amber)
                                    }
                                }
                                IconButton(onClick = { deleteRow(row) }) {
                                    Icon(
                                        Icons.Default.Delete,
                                        if (row.listName == Dicts.SYSTEM) "Отключить" else if (row.listName == Dicts.REMOVED) "Вернуть" else "Удалить",
                                        tint = if (row.listName == Dicts.REMOVED) SettingsPalette.Amber else SettingsPalette.Muted
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (!isSystem) {
            FloatingActionButton(
                onClick = { addDialogOpen = true },
                modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp),
                containerColor = SettingsPalette.Amber,
                contentColor = SettingsPalette.Night
            ) {
                Icon(Icons.Default.Add, "Добавить")
            }
        }
    }

    if (showHelpDialog) {
        AlertDialog(
            onDismissRequest = { showHelpDialog = false },
            containerColor = SettingsPalette.Panel,
            title = { Text(if (kind == Dicts.Kind.STRESS) "Словари ударений" else "Словари замен") },
            text = {
                Text(
                    if (kind == Dicts.Kind.STRESS)
                        "Слова, где движок ставит ударение не туда. Действуют после словаря модели и выбора по смыслу. Ударение задаётся знаком «+» перед гласной или чипами в диалоге."
                    else
                        "Замены применяются до озвучивания. Формат: «ключ = замена». Пустая замена или {skip} пропускает текст. «*» — маска, «\$» в начале — с учётом регистра, «~» в начале — регулярное выражение (\$1, \$2).",
                    color = SettingsPalette.Cream,
                    fontSize = 14.sp
                )
            },
            confirmButton = { TextButton(onClick = { showHelpDialog = false }) { Text("Закрыть", color = SettingsPalette.Amber) } }
        )
    }

    if (showRegexHelp) {
        val html = remember {
            runCatching { ctx.assets.open("regex_help.html").bufferedReader(Charsets.UTF_8).use { it.readText() } }
                .getOrDefault("Справка по регулярным выражениям недоступна.")
        }
        val plain = remember(html) { Html.fromHtml(html, Html.FROM_HTML_MODE_COMPACT).toString() }
        AlertDialog(
            onDismissRequest = { showRegexHelp = false },
            containerColor = SettingsPalette.Panel,
            title = { Text("Регулярные выражения") },
            text = {
                Text(plain, color = SettingsPalette.Cream, fontSize = 13.sp, modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()))
            },
            confirmButton = { TextButton(onClick = { showRegexHelp = false }) { Text("Закрыть", color = SettingsPalette.Amber) } }
        )
    }

    if (showNewDialog) {
        ListNameDialog("Новый список", "", { showNewDialog = false }) { raw ->
            val name = raw.trim()
            when {
                !Dicts.validName(name) -> onMessage("Без / и \\, до 60 символов")
                Dicts.isSystem(name) || Dicts.file(ctx.filesDir, kind, name).exists() -> onMessage("Такое имя уже есть")
                else -> {
                    val f = Dicts.file(ctx.filesDir, kind, name)
                    f.parentFile?.mkdirs()
                    f.writeText("", Charsets.UTF_8)
                    prefs.setCurrent(kind, name)
                    showNewDialog = false
                    reloadKey++
                    onChanged()
                }
            }
        }
    }

    if (showRenameDialog && currentFile != null && !isSystem) {
        ListNameDialog("Переименовать список", curName, { showRenameDialog = false }) { raw ->
            val name = raw.trim()
            when {
                !Dicts.validName(name) -> onMessage("Без / и \\, до 60 символов")
                name == curName -> showRenameDialog = false
                Dicts.isSystem(name) || Dicts.file(ctx.filesDir, kind, name).exists() -> onMessage("Такое имя уже есть")
                else -> {
                    val dst = Dicts.file(ctx.filesDir, kind, name)
                    if (currentFile!!.renameTo(dst)) {
                        if (curName in offSet) prefs.setOff(kind, (offSet - curName) + name)
                        prefs.setCurrent(kind, name)
                        prefs.bumpDictVersion()
                        showRenameDialog = false
                        reloadKey++
                        onChanged()
                    }
                }
            }
        }
    }

    if (showDeleteListDialog && currentFile != null && !isSystem) {
        AlertDialog(
            onDismissRequest = { showDeleteListDialog = false },
            containerColor = SettingsPalette.Panel,
            title = { Text("Удалить список?") },
            text = { Text("Удалить «$curName»? Отменить нельзя.", color = SettingsPalette.Cream) },
            confirmButton = {
                TextButton(onClick = {
                    currentFile!!.delete()
                    prefs.setOff(kind, offSet - curName)
                    prefs.setCurrent(kind, Dicts.MAIN)
                    prefs.bumpDictVersion()
                    showDeleteListDialog = false
                    reloadKey++
                    onChanged()
                }) { Text("Удалить", color = SettingsPalette.Danger) }
            },
            dismissButton = { TextButton(onClick = { showDeleteListDialog = false }) { Text("Отмена", color = SettingsPalette.Muted) } }
        )
    }

    val dialogTargetFile = editRow?.file ?: currentFile
    if ((addDialogOpen || editRow != null) && dialogTargetFile != null) {
        if (kind == Dicts.Kind.STRESS) {
            val editing = editRow
            val initialParsed = editing?.let { DictLines.parseStress(it.rawLine) }
            StressEntryDialog(
                title = if (editing == null) "Добавить ударение" else "Изменить ударение",
                initialWord = initialParsed?.first ?: "",
                initialVariant = initialParsed?.second ?: "",
                onPreview = onPreview,
                onDismiss = { addDialogOpen = false; editRow = null },
                onSave = { line ->
                    saveFileLines(dialogTargetFile) { lines ->
                        if (editing != null && editing.lineIndex in lines.indices) lines[editing.lineIndex] = line
                        else lines.add(line)
                    }
                    addDialogOpen = false
                    editRow = null
                }
            )
        } else {
            val editing = editRow
            val initialParsed = editing?.let { DictLines.parseReplace(it.rawLine) }
            ReplaceEntryDialog(
                title = if (editing == null) "Добавить замену" else "Изменить замену",
                initialKey = initialParsed?.first ?: "",
                initialValue = initialParsed?.second ?: "",
                initialRegex = initialParsed?.third ?: false,
                onRegexHelp = { showRegexHelp = true },
                onPreview = onPreview,
                onDismiss = { addDialogOpen = false; editRow = null },
                onSave = { line ->
                    saveFileLines(dialogTargetFile) { lines ->
                        if (editing != null && editing.lineIndex in lines.indices) lines[editing.lineIndex] = line
                        else lines.add(line)
                    }
                    addDialogOpen = false
                    editRow = null
                }
            )
        }
    }
}

private fun scopeLabel(scope: Dicts.Scope) = when (scope) {
    Dicts.Scope.CURRENT -> "этот список"
    Dicts.Scope.USER -> "свои списки"
    Dicts.Scope.ALL -> "все списки"
    Dicts.Scope.SYSTEM -> "системный"
}

@Composable
private fun ListNameDialog(title: String, initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SettingsPalette.Panel,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(60) },
                singleLine = true,
                label = { Text("Имя списка", color = SettingsPalette.Muted) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = SettingsPalette.Amber,
                    unfocusedBorderColor = SettingsPalette.Divider,
                    focusedTextColor = SettingsPalette.Cream,
                    unfocusedTextColor = SettingsPalette.Cream
                )
            )
        },
        confirmButton = { TextButton(onClick = { onSave(name) }) { Text("Сохранить", color = SettingsPalette.Amber) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена", color = SettingsPalette.Muted) } }
    )
}

@Composable
private fun StressEntryDialog(
    title: String,
    initialWord: String,
    initialVariant: String,
    onPreview: (String) -> Unit,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var word by remember { mutableStateOf(initialWord) }
    val bare = word.replace("+", "").trim().lowercase()
    val vowels = remember(bare) { DictLines.vowelPositions(bare) }
    var selectedPos by remember(bare) {
        mutableStateOf(
            if (initialVariant.isNotEmpty() && initialVariant.replace("+", "").lowercase() == bare) {
                initialVariant.indexOf('+').takeIf { it >= 0 } ?: vowels.firstOrNull()
            } else if ('+' in word) {
                word.trim().indexOf('+').takeIf { it in vowels } ?: vowels.firstOrNull()
            } else vowels.firstOrNull()
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SettingsPalette.Panel,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = word,
                    onValueChange = { word = it },
                    singleLine = true,
                    label = { Text("Слово", color = SettingsPalette.Muted) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = SettingsPalette.Amber,
                        unfocusedBorderColor = SettingsPalette.Divider,
                        focusedTextColor = SettingsPalette.Cream,
                        unfocusedTextColor = SettingsPalette.Cream
                    )
                )
                if (vowels.isNotEmpty()) {
                    Text("Ударная гласная:", color = SettingsPalette.Muted, fontSize = 13.sp)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (pos in vowels) {
                            val candidate = bare.substring(0, pos) + "+" + bare.substring(pos)
                            val display = DictLines.accentDisplay(candidate)
                            FilterChip(
                                selected = selectedPos == pos,
                                onClick = { selectedPos = pos },
                                label = { Text(display) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = SettingsPalette.Amber,
                                    selectedLabelColor = SettingsPalette.Night,
                                    labelColor = SettingsPalette.Cream
                                )
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { onPreview(bare) }) { Text("▶ Как модель", color = SettingsPalette.Muted, fontSize = 13.sp) }
                        selectedPos?.let { pos ->
                            val candidate = bare.substring(0, pos) + "+" + bare.substring(pos)
                            TextButton(onClick = { onPreview(DictLines.accentDisplay(candidate)) }) {
                                Text("▶ С ударением", color = SettingsPalette.Amber, fontSize = 13.sp)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = bare.isNotEmpty() && selectedPos != null,
                onClick = {
                    val pos = selectedPos ?: return@TextButton
                    onSave(DictLines.formatStress(bare, pos))
                }
            ) { Text("Сохранить", color = SettingsPalette.Amber) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена", color = SettingsPalette.Muted) } }
    )
}

@Composable
private fun ReplaceEntryDialog(
    title: String,
    initialKey: String,
    initialValue: String,
    initialRegex: Boolean,
    onRegexHelp: () -> Unit,
    onPreview: (String) -> Unit,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var key by remember { mutableStateOf(initialKey) }
    var value by remember { mutableStateOf(initialValue) }
    var isRegex by remember { mutableStateOf(initialRegex) }
    var sampleOpen by remember { mutableStateOf(false) }
    var sampleText by remember { mutableStateOf("") }

    val line = remember(key, value, isRegex) { DictLines.formatReplace(key.trim(), value, isRegex) }
    val patternError = remember(key, isRegex) {
        if (isRegex && key.isNotBlank()) Replacements.patternError(key.trim()) else null
    }
    val sampleResult = remember(sampleText, line, sampleOpen) {
        if (!sampleOpen || sampleText.isBlank() || key.isBlank() || patternError != null) null
        else Replacements.parse(listOf(line)).apply(sampleText)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SettingsPalette.Panel,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it },
                    singleLine = true,
                    isError = patternError != null,
                    supportingText = patternError?.let { err -> { Text(err, color = SettingsPalette.Danger) } },
                    label = { Text("Что заменить", color = SettingsPalette.Muted) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = SettingsPalette.Amber,
                        unfocusedBorderColor = SettingsPalette.Divider,
                        focusedTextColor = SettingsPalette.Cream,
                        unfocusedTextColor = SettingsPalette.Cream
                    )
                )
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = isRegex,
                            onCheckedChange = { isRegex = it },
                            colors = CheckboxDefaults.colors(checkedColor = SettingsPalette.Amber, checkmarkColor = SettingsPalette.Night)
                        )
                        Text("Regex (~)", color = SettingsPalette.Cream, fontSize = 14.sp)
                    }
                    TextButton(onClick = onRegexHelp) { Text("Справка", color = SettingsPalette.Amber, fontSize = 13.sp) }
                }
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    singleLine = true,
                    label = { Text("На что (пусто = пропустить)", color = SettingsPalette.Muted) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = SettingsPalette.Amber,
                        unfocusedBorderColor = SettingsPalette.Divider,
                        focusedTextColor = SettingsPalette.Cream,
                        unfocusedTextColor = SettingsPalette.Cream
                    )
                )
                TextButton(onClick = { sampleOpen = !sampleOpen }, contentPadding = PaddingValues(0.dp)) {
                    Text(if (sampleOpen) "Проверить на тексте ▴" else "Проверить на тексте ▾", color = SettingsPalette.Amber, fontSize = 13.sp)
                }
                if (sampleOpen) {
                    OutlinedTextField(
                        value = sampleText,
                        onValueChange = { sampleText = it },
                        singleLine = true,
                        label = { Text("Пример текста", color = SettingsPalette.Muted) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = SettingsPalette.Amber,
                            unfocusedBorderColor = SettingsPalette.Divider,
                            focusedTextColor = SettingsPalette.Cream,
                            unfocusedTextColor = SettingsPalette.Cream
                        )
                    )
                    if (sampleResult != null) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text("→ $sampleResult", color = SettingsPalette.Cream, fontSize = 13.sp, modifier = Modifier.weight(1f))
                            IconButton(onClick = { onPreview(sampleResult) }) {
                                Icon(Icons.Default.PlayArrow, "Прослушать", tint = SettingsPalette.Amber)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = key.isNotBlank() && patternError == null,
                onClick = { onSave(line) }
            ) { Text("Сохранить", color = SettingsPalette.Amber) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена", color = SettingsPalette.Muted) } }
    )
}
