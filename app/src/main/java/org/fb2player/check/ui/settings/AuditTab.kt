package org.fb2player.check.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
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
import kotlinx.coroutines.launch
import org.fb2player.check.settings.Audit
import org.fb2player.check.settings.DictLines
import org.fb2player.check.settings.Dicts
import org.fb2player.check.settings.RuVoicePrefs

@Composable
fun AuditTab(
    prefs: RuVoicePrefs,
    version: Int,
    scanBusy: Boolean,
    snackbarHostState: SnackbarHostState,
    onScanBook: () -> Unit,
    onPreview: (String) -> Unit,
    onChanged: () -> Unit,
    onMessage: (String) -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var auditOn by remember { mutableStateOf(prefs.auditNames) }
    var showHidden by remember { mutableStateOf(false) }
    var sortAlpha by remember { mutableStateOf(prefs.auditSortAlpha) }
    var filter by remember { mutableStateOf("") }
    var reloadKey by remember { mutableIntStateOf(0) }
    var confirmClear by remember { mutableStateOf(false) }
    var dialogEntry by remember { mutableStateOf<Audit.Entry?>(null) }

    val entries = remember(version, reloadKey, showHidden, sortAlpha, filter) {
        val raw = prefs.audit.entries(Audit.Kind.NAMES, hidden = showHidden)
        val q = filter.trim().lowercase()
        val filtered = if (q.isEmpty()) raw else raw.filter { it.word.contains(q) || it.context.lowercase().contains(q) }
        if (sortAlpha) filtered.sortedWith(compareBy(Dicts.COLLATOR) { it.word })
        else filtered.sortedByDescending { it.count }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(10.dp))
        Surface(color = SettingsPalette.Panel, shape = RoundedCornerShape(14.dp)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Собирать имена при чтении", color = SettingsPalette.Cream, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                    Text("Незнакомые слова с заглавной не в начале фразы", color = SettingsPalette.Muted, fontSize = 12.sp)
                }
                Switch(
                    checked = auditOn,
                    onCheckedChange = { on ->
                        auditOn = on
                        prefs.auditNames = on
                    },
                    colors = SwitchDefaults.colors(checkedThumbColor = SettingsPalette.Night, checkedTrackColor = SettingsPalette.Amber)
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingsButton("Имена из книги", onScanBook, Modifier.weight(1f), primary = true, enabled = !scanBusy)
            SettingsButton("Очистить", { confirmClear = true }, enabled = entries.isNotEmpty())
        }

        Row(
            Modifier.fillMaxWidth().padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = showHidden,
                    onCheckedChange = { showHidden = it },
                    colors = CheckboxDefaults.colors(checkedColor = SettingsPalette.Amber, checkmarkColor = SettingsPalette.Night)
                )
                Text("Скрытые", color = SettingsPalette.Cream, fontSize = 14.sp)
            }
            TextButton(onClick = {
                sortAlpha = !sortAlpha
                prefs.auditSortAlpha = sortAlpha
            }) {
                Text(if (sortAlpha) "Сорт: А-Я" else "Сорт: частота", color = SettingsPalette.Amber, fontSize = 13.sp)
            }
        }

        OutlinedTextField(
            value = filter,
            onValueChange = { filter = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            leadingIcon = { Icon(Icons.Default.Search, null, tint = SettingsPalette.Muted) },
            placeholder = { Text("Фильтр по именам", color = SettingsPalette.Muted) },
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = SettingsPalette.Amber,
                unfocusedBorderColor = SettingsPalette.Divider,
                focusedTextColor = SettingsPalette.Cream,
                unfocusedTextColor = SettingsPalette.Cream
            )
        )
        Spacer(Modifier.height(8.dp))

        if (entries.isEmpty()) {
            Text(
                if (showHidden) "Скрытых имён нет."
                else "Список пуст. Включите «Собирать имена» или нажмите «Имена из книги».",
                color = SettingsPalette.Muted,
                modifier = Modifier.padding(vertical = 24.dp)
            )
        } else {
            LazyColumn(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                items(entries, key = { it.word }) { e ->
                    Surface(
                        onClick = { dialogEntry = e },
                        color = SettingsPalette.Panel,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "${DictLines.accentDisplay(e.variant)} · ${e.count} раз",
                                    color = SettingsPalette.Cream,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    "«…${e.context}…»",
                                    color = SettingsPalette.Muted,
                                    fontSize = 12.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(onClick = { onPreview(DictLines.accentDisplay(e.variant)) }) {
                                Icon(Icons.Default.PlayArrow, "Прослушать", tint = SettingsPalette.Amber)
                            }
                            TextButton(onClick = {
                                val nextHidden = !e.hidden
                                prefs.audit.hide(Audit.Kind.NAMES, e.word, nextHidden)
                                reloadKey++
                                scope.launch {
                                    val res = snackbarHostState.showSnackbar(
                                        if (nextHidden) "Скрыто" else "Возвращено",
                                        actionLabel = "Отменить",
                                        duration = SnackbarDuration.Short
                                    )
                                    if (res == SnackbarResult.ActionPerformed) {
                                        prefs.audit.hide(Audit.Kind.NAMES, e.word, !nextHidden)
                                        reloadKey++
                                    }
                                }
                            }) {
                                Text(if (e.hidden) "Вернуть" else "Скрыть", color = SettingsPalette.Muted, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            containerColor = SettingsPalette.Panel,
            title = { Text(if (showHidden) "Очистить скрытые?" else "Очистить список имён?") },
            text = { Text("Словари ударений (включая «Имена») не изменятся.", color = SettingsPalette.Cream) },
            confirmButton = {
                TextButton(onClick = {
                    prefs.audit.clear(Audit.Kind.NAMES, hidden = showHidden)
                    confirmClear = false
                    reloadKey++
                }) { Text("Очистить", color = SettingsPalette.Danger) }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Отмена", color = SettingsPalette.Muted) } }
        )
    }

    dialogEntry?.let { entry ->
        AuditToDictDialog(
            entry = entry,
            prefs = prefs,
            onPreview = onPreview,
            onDismiss = { dialogEntry = null },
            onSaved = { targetKind, targetName, line ->
                val f = Dicts.file(ctx.filesDir, targetKind, targetName)
                f.parentFile?.mkdirs()
                val existing = if (f.exists()) f.readText(Charsets.UTF_8) else ""
                val sep = if (existing.isEmpty() || existing.endsWith("\n")) "" else "\n"
                f.writeText(existing + sep + line + "\n", Charsets.UTF_8)
                prefs.audit.remove(Audit.Kind.NAMES, entry.word)
                prefs.bumpDictVersion()
                dialogEntry = null
                reloadKey++
                onChanged()
                onMessage("«${entry.word}» добавлено в «$targetName»")
            }
        )
    }
}

@Composable
private fun AuditToDictDialog(
    entry: Audit.Entry,
    prefs: RuVoicePrefs,
    onPreview: (String) -> Unit,
    onDismiss: () -> Unit,
    onSaved: (Dicts.Kind, String, String) -> Unit
) {
    var replaceMode by remember { mutableStateOf(prefs.auditReplace) }
    val bare = entry.word.lowercase()
    val vowels = remember(bare) { DictLines.vowelPositions(bare) }
    var selectedPos by remember(bare) {
        mutableStateOf(entry.variant.indexOf('+').takeIf { it in vowels } ?: vowels.firstOrNull())
    }
    var replaceValue by remember(entry) { mutableStateOf(entry.variant) }

    val kind = if (replaceMode) Dicts.Kind.REPLACE else Dicts.Kind.STRESS
    val targets = remember(kind) {
        prefs.dictFiles(kind).map { Dicts.name(it) }.filter { !Dicts.isSystem(it) }.ifEmpty { listOf(Dicts.MAIN) }
    }
    var targetName by remember(kind, targets) {
        val preferred = if (replaceMode) prefs.auditReplaceDict else prefs.auditDict(Audit.Kind.NAMES)
        mutableStateOf(if (preferred in targets) preferred else targets.first())
    }
    var targetMenu by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SettingsPalette.Panel,
        title = { Text(entry.word) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("«…${entry.context}…»", color = SettingsPalette.Muted, fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !replaceMode,
                        onClick = { replaceMode = false; prefs.auditReplace = false },
                        label = { Text("Ударение") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = SettingsPalette.Amber,
                            selectedLabelColor = SettingsPalette.Night,
                            labelColor = SettingsPalette.Cream
                        )
                    )
                    FilterChip(
                        selected = replaceMode,
                        onClick = { replaceMode = true; prefs.auditReplace = true },
                        label = { Text("Замена") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = SettingsPalette.Amber,
                            selectedLabelColor = SettingsPalette.Night,
                            labelColor = SettingsPalette.Cream
                        )
                    )
                }

                if (!replaceMode) {
                    if (vowels.isNotEmpty()) {
                        Text("Ударная гласная:", color = SettingsPalette.Muted, fontSize = 13.sp)
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (pos in vowels) {
                                val cand = bare.substring(0, pos) + "+" + bare.substring(pos)
                                FilterChip(
                                    selected = selectedPos == pos,
                                    onClick = { selectedPos = pos },
                                    label = { Text(DictLines.accentDisplay(cand)) },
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
                                val cand = bare.substring(0, pos) + "+" + bare.substring(pos)
                                TextButton(onClick = { onPreview(DictLines.accentDisplay(cand)) }) {
                                    Text("▶ С ударением", color = SettingsPalette.Amber, fontSize = 13.sp)
                                }
                            }
                        }
                    }
                } else {
                    OutlinedTextField(
                        value = replaceValue,
                        onValueChange = { replaceValue = it },
                        singleLine = true,
                        label = { Text("На что (с «ё» или «+»)", color = SettingsPalette.Muted) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = SettingsPalette.Amber,
                            unfocusedBorderColor = SettingsPalette.Divider,
                            focusedTextColor = SettingsPalette.Cream,
                            unfocusedTextColor = SettingsPalette.Cream
                        )
                    )
                }

                Box {
                    OutlinedButton(
                        onClick = { targetMenu = true },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, SettingsPalette.Divider)
                    ) {
                        Text("В список: $targetName", color = SettingsPalette.Cream, modifier = Modifier.weight(1f))
                        Text("▼", color = SettingsPalette.Muted, fontSize = 11.sp)
                    }
                    DropdownMenu(
                        expanded = targetMenu,
                        onDismissRequest = { targetMenu = false },
                        containerColor = SettingsPalette.Panel
                    ) {
                        for (t in targets) {
                            DropdownMenuItem(
                                text = { Text(t, color = if (t == targetName) SettingsPalette.Amber else SettingsPalette.Cream) },
                                onClick = {
                                    targetMenu = false
                                    targetName = t
                                    if (replaceMode) prefs.auditReplaceDict = t
                                    else prefs.setAuditDict(Audit.Kind.NAMES, t)
                                }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = if (replaceMode) replaceValue.isNotBlank() else selectedPos != null,
                onClick = {
                    val line = if (replaceMode) DictLines.formatReplace(bare, replaceValue.trim(), false)
                    else DictLines.formatStress(bare, selectedPos ?: return@TextButton)
                    onSaved(kind, targetName, line)
                }
            ) { Text("Сохранить", color = SettingsPalette.Amber) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена", color = SettingsPalette.Muted) } }
    )
}
