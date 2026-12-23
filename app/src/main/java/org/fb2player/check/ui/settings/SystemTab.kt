package org.fb2player.check.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 1-й таб «Система» окна настроек (бывшее системное меню FB2Player).
 * Управление размером шрифта переделано в компактную строку `− | 21 sp | +` с предпросмотром,
 * БЕЗ слайдера (по согласованию с пользователем), диапазон 12–40 sp.
 */
@Composable
fun SystemTab(
    bookOpen: Boolean,
    fontOffset: Int,
    onFontChange: (Int) -> Unit,
    onHome: () -> Unit,
    onAddBookmark: () -> Unit,
    onBookmarks: () -> Unit,
    onHistory: () -> Unit,
    onRetry: () -> Unit,
    onVoiceRu: () -> Unit,
    onVoiceEn: () -> Unit,
    onVoiceDe: () -> Unit,
    onDownloadVoice: () -> Unit,
    onLicenses: () -> Unit,
    selectedRuLabel: String = "Kseniya",
    selectedEnLabel: String = "Авто",
    selectedDeLabel: String = "Не выбран",
    externalTtsFullPipeline: Boolean = true,
    onExternalTtsFullPipelineChange: (Boolean) -> Unit = {}
) {
    val spValue = (21 + fontOffset).coerceIn(12, 40)
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (bookOpen) {
            SettingsButton(
                label = "Home (к библиотеке)",
                onClick = onHome,
                modifier = Modifier.fillMaxWidth(),
                icon = Icons.Default.Home
            )
            SectionLabel("Книга")
            SettingsButton("Добавить закладку", onAddBookmark, Modifier.fillMaxWidth())
            SettingsButton("Закладки", onBookmarks, Modifier.fillMaxWidth())
            SettingsButton("История переходов", onHistory, Modifier.fillMaxWidth())
            SettingsButton("Повторить подготовку звука", onRetry, Modifier.fillMaxWidth())
        }

        SectionLabel("Голоса")
        VoiceRow("Русский голос", selectedRuLabel, onVoiceRu)
        VoiceRow("Google TTS: английский", selectedEnLabel, onVoiceEn)
        VoiceRow("Google TTS: немецкий", selectedDeLabel, onVoiceDe)
        SettingsButton("Скачать TTS голос", onDownloadVoice, Modifier.fillMaxWidth())
        Surface(
            color = SettingsPalette.Panel,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, SettingsPalette.Divider)
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "Полная обработка для внешнего TTS",
                        color = SettingsPalette.Cream,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        "Передавать все ударения, нормализацию чисел/единиц и правила",
                        color = SettingsPalette.Muted,
                        fontSize = 12.sp
                    )
                }
                Switch(
                    checked = externalTtsFullPipeline,
                    onCheckedChange = onExternalTtsFullPipelineChange,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = SettingsPalette.Night,
                        checkedTrackColor = SettingsPalette.Amber
                    )
                )
            }
        }

        SectionLabel("Размер текста")
        Surface(
            color = SettingsPalette.Panel,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, SettingsPalette.Divider)
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Размер шрифта", color = SettingsPalette.Cream, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        FilledTonalButton(
                            onClick = { onFontChange(-1) },
                            enabled = fontOffset > -9,
                            modifier = Modifier.size(width = 52.dp, height = 44.dp),
                            contentPadding = PaddingValues(0.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = SettingsPalette.PanelAlt,
                                contentColor = SettingsPalette.Cream
                            )
                        ) { Text("−", fontSize = 22.sp, fontWeight = FontWeight.Bold) }

                        Text(
                            "$spValue sp",
                            color = SettingsPalette.Amber,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold
                        )

                        FilledTonalButton(
                            onClick = { onFontChange(1) },
                            enabled = fontOffset < 19,
                            modifier = Modifier.size(width = 52.dp, height = 44.dp),
                            contentPadding = PaddingValues(0.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = SettingsPalette.PanelAlt,
                                contentColor = SettingsPalette.Cream
                            )
                        ) { Text("+", fontSize = 22.sp, fontWeight = FontWeight.Bold) }
                    }
                }
                Text(
                    "Аа · Пример текста (с учётом системного масштаба)",
                    color = SettingsPalette.Cream,
                    fontSize = spValue.sp,
                    lineHeight = (spValue * 1.25f).sp
                )
                Text(
                    "Диапазон 12–40 sp. Изменение не сдвигает позицию чтения.",
                    color = SettingsPalette.Muted,
                    fontSize = 12.sp
                )
            }
        }

        Spacer(Modifier.height(4.dp))
        SettingsButton("Лицензии и атрибуция", onLicenses, Modifier.fillMaxWidth())
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text.uppercase(),
        color = SettingsPalette.Muted,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 6.dp, start = 4.dp)
    )
}

@Composable
private fun VoiceRow(title: String, value: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        color = SettingsPalette.Panel,
        shape = RoundedCornerShape(14.dp)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(title, color = SettingsPalette.Cream, fontSize = 16.sp, modifier = Modifier.weight(1f))
            Text(value, color = SettingsPalette.Amber, fontSize = 14.sp, maxLines = 1)
        }
    }
}
