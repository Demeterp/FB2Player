package org.fb2player.check.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.fb2player.check.settings.RuVoicePrefs
import ru.kost.ruvoice.text.Rules

@Composable
fun RulesTab(prefs: RuVoicePrefs) {
    var query by remember { mutableStateOf("") }
    var rulesOff by remember { mutableStateOf(prefs.rulesOff) }
    var maxLen by remember { mutableIntStateOf(prefs.maxLen) }
    var focusLevel by remember { mutableIntStateOf(prefs.focusLevel) }
    val rules = remember(rulesOff, maxLen, focusLevel) { Rules(rulesOff, maxLen, focusLevel) }

    val q = query.trim().lowercase()
    val filtered = remember(q) {
        if (q.isEmpty()) RulesCatalog.all
        else RulesCatalog.all.filter {
            it.title.lowercase().contains(q) || it.hint.lowercase().contains(q) || it.key.lowercase().contains(q)
        }
    }
    val grouped = remember(filtered) {
        val order = listOf("split", "stress", "numbers", "abbrev", "misc", "audio")
        order.mapNotNull { sec ->
            val items = filtered.filter { it.section == sec }
            if (items.isEmpty()) null else sec to items
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            leadingIcon = { Icon(Icons.Default.Search, null, tint = SettingsPalette.Muted) },
            placeholder = { Text("Найти правило", color = SettingsPalette.Muted) },
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = SettingsPalette.Amber,
                unfocusedBorderColor = SettingsPalette.Divider,
                focusedTextColor = SettingsPalette.Cream,
                unfocusedTextColor = SettingsPalette.Cream
            )
        )
        Spacer(Modifier.height(8.dp))

        LazyColumn(
            Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            for ((section, items) in grouped) {
                item(key = "sec_$section") {
                    Text(
                        (RulesCatalog.sectionTitles[section] ?: section).uppercase(),
                        color = SettingsPalette.Amber,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 10.dp, bottom = 2.dp, start = 4.dp)
                    )
                }
                items(items, key = { it.key }) { meta ->
                    val checked = rules.on(meta.key)
                    Surface(color = SettingsPalette.Panel, shape = RoundedCornerShape(14.dp)) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f).padding(end = 10.dp)) {
                                Text(meta.title, color = SettingsPalette.Cream, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                                Text(meta.hint, color = SettingsPalette.Muted, fontSize = 12.sp, lineHeight = 16.sp)
                            }
                            Switch(
                                checked = checked,
                                onCheckedChange = { on ->
                                    prefs.setRule(meta.key, on)
                                    rulesOff = prefs.rulesOff
                                },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = SettingsPalette.Night,
                                    checkedTrackColor = SettingsPalette.Amber
                                )
                            )
                        }
                    }
                }
            }

            if (q.isEmpty()) {
                item(key = "chunk_settings") {
                    Text(
                        "ДЛИНА ФРАГМЕНТА",
                        color = SettingsPalette.Amber,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 10.dp, bottom = 2.dp, start = 4.dp)
                    )
                    Surface(color = SettingsPalette.Panel, shape = RoundedCornerShape(14.dp)) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("Макс. длина фрагмента", color = SettingsPalette.Cream, fontSize = 16.sp)
                                Text("$maxLen симв.", color = SettingsPalette.Amber, fontWeight = FontWeight.Bold)
                            }
                            Slider(
                                value = maxLen.toFloat(),
                                onValueChange = { maxLen = (it.toInt() / 50) * 50 },
                                onValueChangeFinished = { prefs.maxLen = maxLen },
                                valueRange = Rules.MAX_LEN_MIN.toFloat()..Rules.MAX_LEN_MAX.toFloat(),
                                colors = SliderDefaults.colors(thumbColor = SettingsPalette.Amber, activeTrackColor = SettingsPalette.Amber)
                            )
                            Text("Диапазон ${Rules.MAX_LEN_MIN}–${Rules.MAX_LEN_MAX} символов.", color = SettingsPalette.Muted, fontSize = 12.sp)
                        }
                    }
                }
            }

            if (filtered.isEmpty()) {
                item {
                    Text(
                        "Ничего не найдено",
                        color = SettingsPalette.Muted,
                        modifier = Modifier.padding(vertical = 24.dp)
                    )
                }
            }
        }
    }
}
