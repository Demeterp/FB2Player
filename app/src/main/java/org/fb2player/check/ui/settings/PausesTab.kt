package org.fb2player.check.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.fb2player.check.settings.RuVoicePrefs
import java.util.Locale

/**
 * Таб «Паузы и голос»: паузы (предложение/абзац/запятая/тире), высота и громкость голоса,
 * «Прослушать» и «Разбор». Таймер выгрузки моделей по простою НЕ переносится.
 */
@Composable
fun PausesTab(
    prefs: RuVoicePrefs,
    onPreview: (String) -> Unit,
    onAnalyze: (String) -> Unit
) {
    var pauseSentence by remember { mutableIntStateOf(prefs.sentencePauseMs) }
    var pauseParagraph by remember { mutableIntStateOf(prefs.paragraphPauseMs) }
    var pauseComma by remember { mutableIntStateOf(prefs.commaPauseMs) }
    var pauseDash by remember { mutableIntStateOf(prefs.dashPauseMs) }
    var pitch by remember { mutableFloatStateOf(prefs.pitch) }
    var volume by remember { mutableFloatStateOf(prefs.volume) }
    var shakeKeepAwake by remember { mutableStateOf(prefs.shakeKeepAwake) }
    var shakeThreshold by remember { mutableFloatStateOf(prefs.shakeThreshold) }
    var previewText by remember { mutableStateOf(prefs.previewText) }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            "ПАУЗЫ",
            color = SettingsPalette.Amber,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 4.dp)
        )
        Surface(color = SettingsPalette.Panel, shape = RoundedCornerShape(14.dp)) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Тишина, добавляемая движком в звук. 0 — только пауза самой модели.",
                    color = SettingsPalette.Muted,
                    fontSize = 12.sp
                )
                PauseSlider("После предложения", pauseSentence, 0..2000, 50) {
                    pauseSentence = it
                    prefs.sentencePauseMs = it
                }
                PauseSlider("После абзаца", pauseParagraph, 0..3000, 50) {
                    pauseParagraph = it
                    prefs.paragraphPauseMs = it
                }
                PauseSlider("После запятой", pauseComma, 0..1000, 25) {
                    pauseComma = it
                    prefs.commaPauseMs = it
                }
                PauseSlider("На тире", pauseDash, 0..1000, 25) {
                    pauseDash = it
                    prefs.dashPauseMs = it
                }
            }
        }

        Text(
            "ВЫСОТА И ГРОМКОСТЬ",
            color = SettingsPalette.Amber,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 4.dp)
        )
        Surface(color = SettingsPalette.Panel, shape = RoundedCornerShape(14.dp)) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FloatSlider("Высота голоса", pitch, 0.5f..2.0f, "×%.2f") {
                    pitch = it
                    prefs.pitch = it
                }
                FloatSlider("Громкость голоса", volume, 0.5f..3.0f, "×%.2f") {
                    volume = it
                    prefs.volume = it
                }
                Text(
                    "Громкость выше ×1 усиливает встроенный голос с мягким ограничением, чтобы звук не хрипел.",
                    color = SettingsPalette.Muted,
                    fontSize = 12.sp
                )
            }
        }

        Text(
            "ТАЙМЕР СНА",
            color = SettingsPalette.Amber,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 4.dp)
        )
        Surface(color = SettingsPalette.Panel, shape = RoundedCornerShape(14.dp)) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Потряхивание не дает спать",
                            color = SettingsPalette.Cream,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            "За 4 мин до сна слушает акселерометр: движение сбрасывает таймер с мелодичным колокольчиком",
                            color = SettingsPalette.Muted,
                            fontSize = 12.sp
                        )
                    }
                    Switch(
                        checked = shakeKeepAwake,
                        onCheckedChange = {
                            shakeKeepAwake = it
                            prefs.shakeKeepAwake = it
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = SettingsPalette.Night,
                            checkedTrackColor = SettingsPalette.Amber
                        )
                    )
                }
                if (shakeKeepAwake) {
                    FloatSlider("", shakeThreshold, 1.0f..6.0f, "%.1f м/с²") {
                        shakeThreshold = it
                        prefs.shakeThreshold = it
                    }
                    Text(
                        "Меньше — чувствительнее. По умолчанию 2,5 м/с².",
                        color = SettingsPalette.Muted,
                        fontSize = 10.sp
                    )
                }
            }
        }

        Text(
            "ПРОВЕРКА И РАЗБОР",
            color = SettingsPalette.Amber,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 4.dp)
        )
        OutlinedTextField(
            value = previewText,
            onValueChange = {
                previewText = it
                prefs.previewText = it
            },
            label = { Text("Текст для проверки", color = SettingsPalette.Muted) },
            modifier = Modifier.fillMaxWidth().heightIn(min = 100.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = SettingsPalette.Amber,
                unfocusedBorderColor = SettingsPalette.Divider,
                focusedTextColor = SettingsPalette.Cream,
                unfocusedTextColor = SettingsPalette.Cream
            )
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SettingsButton(
                label = "Прослушать",
                onClick = { onPreview(previewText.ifBlank { RuVoicePrefs.DEFAULT_PREVIEW }) },
                modifier = Modifier.weight(1f),
                primary = true
            )
            SettingsButton(
                label = "Разбор",
                onClick = { onAnalyze(previewText.ifBlank { RuVoicePrefs.DEFAULT_PREVIEW }) },
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun PauseSlider(label: String, value: Int, range: IntRange, step: Int, onChange: (Int) -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = SettingsPalette.Cream, fontSize = 15.sp)
            Text("$value мс", color = SettingsPalette.Amber, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        }
        Slider(
            value = value.toFloat(),
            onValueChange = {
                val snapped = ((it.toInt() + step / 2) / step) * step
                onChange(snapped.coerceIn(range.first, range.last))
            },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            colors = SliderDefaults.colors(thumbColor = SettingsPalette.Amber, activeTrackColor = SettingsPalette.Amber)
        )
    }
}

@Composable
private fun FloatSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, fmt: String, onChange: (Float) -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = SettingsPalette.Cream, fontSize = 15.sp)
            Text(String.format(Locale.GERMAN, fmt, value), color = SettingsPalette.Amber, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        }
        Slider(
            value = value,
            onValueChange = { onChange((kotlin.math.round(it * 20f) / 20f).coerceIn(range.start, range.endInclusive)) },
            valueRange = range,
            colors = SliderDefaults.colors(thumbColor = SettingsPalette.Amber, activeTrackColor = SettingsPalette.Amber)
        )
    }
}
