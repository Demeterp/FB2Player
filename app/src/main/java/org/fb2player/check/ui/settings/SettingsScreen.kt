package org.fb2player.check.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.fb2player.check.settings.Dicts
import org.fb2player.check.settings.Profiles
import org.fb2player.check.settings.RuVoicePrefs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    initialTab: Int,
    onClose: () -> Unit,
    prefs: RuVoicePrefs,
    profiles: Profiles,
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
    onSystemTtsSettings: () -> Unit = {},
    onLicenses: () -> Unit,
    selectedRuLabel: String,
    selectedEnLabel: String,
    selectedDeLabel: String,
    currentVoiceKey: String,
    onPreviewText: (String) -> Unit,
    onAnalyzeText: (String) -> Unit,
    onExportJson: () -> Unit,
    onImportJson: () -> Unit,
    onImportDict: (Dicts.Kind) -> Unit,
    onExportDict: (Dicts.Kind, String) -> Unit,
    onScanBook: () -> Unit,
    scanBusy: Boolean,
    refreshVersion: Int,
    onSettingsChanged: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val tabs = listOf("Система", "Ударения", "Замены", "Имена", "Правила", "Паузы", "Профили")
    var tab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, tabs.lastIndex)) }
    var menuExpanded by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    var localVersion by remember { mutableIntStateOf(0) }
    val combinedVersion = refreshVersion + localVersion

    BackHandler { onClose() }

    Scaffold(
        containerColor = SettingsPalette.Night,
        snackbarHost = {
            SnackbarHost(snackbarHostState) { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = SettingsPalette.Panel,
                    contentColor = SettingsPalette.Cream,
                    actionColor = SettingsPalette.Amber
                )
            }
        },
        topBar = {
            Column {
                TopAppBar(
                    title = { Text("Настройки", color = SettingsPalette.Cream, fontWeight = FontWeight.Bold) },
                    navigationIcon = {
                        IconButton(onClick = onClose) {
                            Icon(Icons.Default.ArrowBack, "Назад", tint = SettingsPalette.Cream)
                        }
                    },
                    actions = {
                        Box {
                            IconButton(onClick = { menuExpanded = true }) {
                                Icon(Icons.Default.MoreVert, "Меню настроек", tint = SettingsPalette.Cream)
                            }
                            DropdownMenu(
                                expanded = menuExpanded,
                                onDismissRequest = { menuExpanded = false },
                                containerColor = SettingsPalette.Panel
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Экспорт настроек (JSON)…", color = SettingsPalette.Cream) },
                                    onClick = { menuExpanded = false; onExportJson() }
                                )
                                DropdownMenuItem(
                                    text = { Text("Импорт настроек (JSON)…", color = SettingsPalette.Cream) },
                                    onClick = { menuExpanded = false; onImportJson() }
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = SettingsPalette.Night)
                )
                ScrollableTabRow(
                    selectedTabIndex = tab,
                    containerColor = SettingsPalette.Night,
                    contentColor = SettingsPalette.Amber,
                    edgePadding = 12.dp,
                    indicator = { positions ->
                        if (tab in positions.indices) {
                            TabRowDefaults.SecondaryIndicator(
                                modifier = Modifier.tabIndicatorOffset(positions[tab]),
                                height = 3.dp,
                                color = SettingsPalette.Amber
                            )
                        }
                    },
                    divider = { HorizontalDivider(color = SettingsPalette.Divider) }
                ) {
                    tabs.forEachIndexed { idx, title ->
                        Tab(
                            selected = tab == idx,
                            onClick = { tab = idx },
                            text = {
                                Text(
                                    title,
                                    color = if (tab == idx) SettingsPalette.Amber else SettingsPalette.Muted,
                                    fontSize = 15.sp,
                                    fontWeight = if (tab == idx) FontWeight.Bold else FontWeight.Medium
                                )
                            }
                        )
                    }
                }
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (tab) {
                0 -> {
                    var extFull by remember { mutableStateOf(prefs.externalTtsFullPipeline) }
                    SystemTab(
                        bookOpen = bookOpen,
                        fontOffset = fontOffset,
                        onFontChange = onFontChange,
                        onHome = { onClose(); onHome() },
                        onAddBookmark = onAddBookmark,
                        onBookmarks = onBookmarks,
                        onHistory = onHistory,
                        onRetry = { onRetry(); onClose() },
                        onVoiceRu = onVoiceRu,
                        onVoiceEn = onVoiceEn,
                        onVoiceDe = onVoiceDe,
                        onDownloadVoice = onDownloadVoice,
                        onSystemTtsSettings = onSystemTtsSettings,
                        onLicenses = onLicenses,
                        selectedRuLabel = selectedRuLabel,
                        selectedEnLabel = selectedEnLabel,
                        selectedDeLabel = selectedDeLabel,
                        externalTtsFullPipeline = extFull,
                        onExternalTtsFullPipelineChange = {
                            extFull = it
                            prefs.externalTtsFullPipeline = it
                            onSettingsChanged()
                        }
                    )
                }
                1 -> DictTab(
                    kind = Dicts.Kind.STRESS,
                    prefs = prefs,
                    version = combinedVersion,
                    snackbarHostState = snackbarHostState,
                    onPreview = onPreviewText,
                    onImport = { onImportDict(Dicts.Kind.STRESS) },
                    onExport = { name -> onExportDict(Dicts.Kind.STRESS, name) },
                    onChanged = { onSettingsChanged() },
                    onMessage = onShowMessage
                )
                2 -> DictTab(
                    kind = Dicts.Kind.REPLACE,
                    prefs = prefs,
                    version = combinedVersion,
                    snackbarHostState = snackbarHostState,
                    onPreview = onPreviewText,
                    onImport = { onImportDict(Dicts.Kind.REPLACE) },
                    onExport = { name -> onExportDict(Dicts.Kind.REPLACE, name) },
                    onChanged = { onSettingsChanged() },
                    onMessage = onShowMessage
                )
                3 -> AuditTab(
                    prefs = prefs,
                    version = combinedVersion,
                    scanBusy = scanBusy,
                    snackbarHostState = snackbarHostState,
                    onScanBook = onScanBook,
                    onPreview = onPreviewText,
                    onChanged = { onSettingsChanged() },
                    onMessage = onShowMessage
                )
                4 -> RulesTab(prefs = prefs)
                5 -> PausesTab(
                    prefs = prefs,
                    onPreview = onPreviewText,
                    onAnalyze = onAnalyzeText
                )
                6 -> ProfilesTab(
                    profiles = profiles,
                    currentVoiceKey = currentVoiceKey,
                    onSwitched = {
                        localVersion++
                        onSettingsChanged()
                    },
                    onMessage = onShowMessage
                )
            }
        }
    }
}
