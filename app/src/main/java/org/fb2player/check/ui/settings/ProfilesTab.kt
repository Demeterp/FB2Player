package org.fb2player.check.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.fb2player.check.settings.Profiles

@Composable
fun ProfilesTab(
    profiles: Profiles,
    currentVoiceKey: String,
    onSwitched: () -> Unit,
    onMessage: (String) -> Unit
) {
    var list by remember { mutableStateOf(profiles.list()) }
    var activeId by remember { mutableStateOf(profiles.active().id) }
    var binds by remember { mutableStateOf(profiles.binds()) }
    var addDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<Profiles.Profile?>(null) }
    var deleteTarget by remember { mutableStateOf<Profiles.Profile?>(null) }

    fun refresh() {
        list = profiles.list()
        activeId = profiles.active().id
        binds = profiles.binds()
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 12.dp, bottom = 84.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Text(
                    "Профиль хранит правила обработки текста, паузы, высоту и громкость голоса и список выключенных словарей. Сами файлы словарей общие.",
                    color = SettingsPalette.Muted,
                    fontSize = 13.sp
                )
            }
            items(list, key = { it.id }) { p ->
                val isActive = p.id == activeId
                val boundVoice = binds.entries.firstOrNull { it.value == p.id }?.key
                Surface(
                    onClick = {
                        if (!isActive) {
                            profiles.switchTo(p.id)
                            refresh()
                            onSwitched()
                            onMessage("Профиль «${p.name}» включён")
                        }
                    },
                    color = SettingsPalette.Panel,
                    shape = RoundedCornerShape(14.dp),
                    border = if (isActive) BorderStroke(2.dp, SettingsPalette.Amber) else null
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(p.name, color = SettingsPalette.Cream, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                                if (isActive) Text("активный", color = SettingsPalette.Amber, fontSize = 12.sp)
                            }
                            if (boundVoice != null) {
                                Text("Привязан к голосу: $boundVoice", color = SettingsPalette.Muted, fontSize = 12.sp)
                            }
                        }
                        TextButton(onClick = {
                            if (boundVoice == currentVoiceKey) {
                                profiles.bind(p.id, null)
                                onMessage("Привязка снята")
                            } else {
                                profiles.bind(p.id, currentVoiceKey)
                                onMessage("Привязан к голосу $currentVoiceKey")
                            }
                            refresh()
                        }) {
                            Text(if (boundVoice == currentVoiceKey) "Отвязать" else "К голосу", color = SettingsPalette.Amber, fontSize = 12.sp)
                        }
                        if (!p.main) {
                            IconButton(onClick = { renameTarget = p }) {
                                Icon(Icons.Default.Edit, "Переименовать", tint = SettingsPalette.Muted)
                            }
                            IconButton(onClick = { deleteTarget = p }) {
                                Icon(Icons.Default.Delete, "Удалить", tint = SettingsPalette.Danger)
                            }
                        }
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = { addDialog = true },
            modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp),
            containerColor = SettingsPalette.Amber,
            contentColor = SettingsPalette.Night
        ) {
            Icon(Icons.Default.Add, "Новый профиль")
        }
    }

    if (addDialog) {
        ProfileNameDialog(
            title = "Новый профиль",
            initial = "",
            onDismiss = { addDialog = false },
            onSave = { name ->
                when {
                    name.isBlank() -> onMessage("Введите имя профиля")
                    !profiles.nameFree(name) -> onMessage("Такое имя уже есть")
                    else -> {
                        profiles.add(name)
                        refresh()
                        onSwitched()
                        addDialog = false
                    }
                }
            }
        )
    }

    renameTarget?.let { target ->
        ProfileNameDialog(
            title = "Переименовать профиль",
            initial = target.name,
            onDismiss = { renameTarget = null },
            onSave = { name ->
                when {
                    name.isBlank() -> onMessage("Введите имя профиля")
                    !profiles.nameFree(name, target.id) -> onMessage("Такое имя уже есть")
                    else -> {
                        profiles.rename(target.id, name)
                        refresh()
                        renameTarget = null
                    }
                }
            }
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            containerColor = SettingsPalette.Panel,
            title = { Text("Удалить профиль?") },
            text = { Text("Удалить «${target.name}»? Отменить нельзя.", color = SettingsPalette.Cream) },
            confirmButton = {
                TextButton(onClick = {
                    profiles.delete(target.id)
                    refresh()
                    onSwitched()
                    deleteTarget = null
                }) { Text("Удалить", color = SettingsPalette.Danger) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Отмена", color = SettingsPalette.Muted) }
            }
        )
    }
}

@Composable
private fun ProfileNameDialog(title: String, initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SettingsPalette.Panel,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(40) },
                singleLine = true,
                label = { Text("Имя профиля", color = SettingsPalette.Muted) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = SettingsPalette.Amber,
                    unfocusedBorderColor = SettingsPalette.Divider,
                    focusedTextColor = SettingsPalette.Cream,
                    unfocusedTextColor = SettingsPalette.Cream
                )
            )
        },
        confirmButton = {
            TextButton(onClick = { onSave(name.trim()) }) { Text("Сохранить", color = SettingsPalette.Amber) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена", color = SettingsPalette.Muted) }
        }
    )
}
