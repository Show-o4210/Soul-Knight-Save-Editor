package com.example.soul_knight_save_editor.unlock

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable internal fun SavesPage(model: AssistantModel, modifier: Modifier) {
    val state = model.state
    val free = state.mode == AssistantMode.FREE
    var manual by rememberSaveable { mutableStateOf(false) }
    var switching by rememberSaveable { mutableStateOf(false) }
    var packageDraft by rememberSaveable(state.packageName) { mutableStateOf(state.packageName) }
    val candidate = state.knownGames.firstOrNull { it.packageName == state.packageName }
    val label = if (state.packageName == GameVersions.ORIGINAL) "Soul Knight · Original (default)"
        else candidate?.label?.takeUnless { it == state.packageName } ?: "Saved channel version"
    if (switching) {
        val refreshingVersions by produceState(true, model) {
            model.refreshGameVersions()
            value = false
        }
        AlertDialog(onDismissRequest = { switching = false },
            title = { Text("Switch game version") },
            text = { Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("The original version is always kept. After switching, only the selected package name is read; saves from different versions are not merged.", style = MaterialTheme.typography.bodySmall)
                state.knownGames.forEach { game ->
                    Row(Modifier.fillMaxWidth().selectable(selected = game.packageName == state.packageName,
                        enabled = !state.busy && state.pending.isEmpty(), role = Role.RadioButton,
                        onClick = { model.packageName(game.packageName); switching = false })
                        .testTag("saved-game-${game.packageName}").padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = game.packageName == state.packageName, onClick = null)
                        Column(Modifier.weight(1f).padding(start = 10.dp)) {
                            Text(if (game.packageName == GameVersions.ORIGINAL) "Soul Knight · Original (default)"
                                else game.label.takeUnless { it == game.packageName } ?: "Custom channel",
                                fontWeight = FontWeight.SemiBold)
                            Text(game.packageName, style = MaterialTheme.typography.bodySmall)
                            if (!refreshingVersions && game.version != "Unknown version") Text(game.version, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            } }, confirmButton = { TextButton({ switching = false }) { Text("Close") } })
    }
    LazyColumn(modifier.testTag("saves-list"), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 14.dp)) {
        item { Panel(title = "Local save", help = HelpTopics.saves) {
            Text(label, fontWeight = FontWeight.SemiBold)
            Text(state.packageName, style = MaterialTheme.typography.bodySmall)
            candidate?.version?.takeUnless { it == "Unknown version" }?.let { Text(it, style = MaterialTheme.typography.labelSmall) }
            OutlinedButton({ switching = true }, enabled = !state.busy && state.pending.isEmpty(),
                modifier = Modifier.fillMaxWidth().testTag("switch-game")) { Text("Switch game version (${state.knownGames.size})") }
            Button(if (free) model::freeScan else if (state.pinnedTarget == null) model::scan else model::refresh, enabled = !state.busy && state.pending.isEmpty(), modifier = Modifier.fillMaxWidth().testTag("scan-selected-game")) {
                Text(if (free) "Load .data files" else if (state.pinnedTarget == null) "Load save" else "Refresh save")
            }
            if (!free && state.pinnedTarget != null) Row {
                Text("Save location remembered", Modifier.weight(1f), style = MaterialTheme.typography.labelSmall)
                TextButton(model::scan, enabled = !state.busy && state.pending.isEmpty()) { Text("Find again") }
            }
            TextButton({ manual = !manual }, enabled = !state.busy && state.pending.isEmpty()) { Text(if (manual) "Hide add channel ∧" else "Add another channel (package name) ∨") }
            AnimatedVisibility(manual) { Column {
                OutlinedTextField(packageDraft, { packageDraft = it }, label = { Text("Game package name (advanced)") },
                    enabled = !state.busy, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("target-package"))
                TextButton({ model.packageName(packageDraft); manual = false }, enabled = !state.busy && state.pending.isEmpty() && SaveLayout.packagePattern.matches(packageDraft.trim())) { Text("Save and switch") }
            } }
        } }
        item { Status(state) }
        if (state.pending.isNotEmpty()) item { Panel {
            Text("There is an unfinished write-back. Restore it first.", fontWeight = FontWeight.Bold)
            Button({ model.page(AssistantPage.BACKUPS) }, enabled = !state.busy) { Text("Go to Backup & Restore in Settings") }
        } }
        if (free && state.freeSnapshot != null) item { Panel {
            Text("Loaded ${state.freeSources.size} .data files")
            Button({ model.tab(WorkspaceTabs.free) }, enabled = !state.busy) { Text("Choose files and export") }
        } }
        (if (free) null else state.snapshot)?.let { snapshot -> item { Panel(title = "Current save", help = HelpTopics.saves) {
            Text("${snapshot.files.size} saves · ${state.accounts.size} accounts", style = MaterialTheme.typography.bodySmall)
            if (state.accounts.size > 1) {
                Text("Choose the account in this version:")
                state.accounts.forEach { account ->
                    OutlinedButton({ model.account(account) }, enabled = !state.busy && state.catalog?.account != account) {
                        Text((if (account.isEmpty()) "Local account" else "Account …${account.takeLast(4)}") + if (state.catalog?.account == account) " · selected" else "")
                    }
                }
            }
            state.catalog?.let { catalog ->
                Text("Save format", fontWeight = FontWeight.SemiBold)
                SaveDataModePicker(state.dataMode, !state.busy && state.pending.isEmpty(), model::dataMode)
                Text(state.dataMode?.let { if (it == SaveDataMode.MODERN)
                    "Only edits new-format shards, keeping both read switches." else "Only edits legacy-format shards, setting existing read switches to 0." }
                    ?: "Choose the format for this edit.", style = MaterialTheme.typography.bodySmall)
                val detected = SaveDataMode.detected(snapshot, catalog.account)
                Text("Game read config: ${detected?.let { "${it.label} ${it.extension}" } ?: "Unconfirmed"}",
                    style = MaterialTheme.typography.labelSmall)
                if (detected != null && state.dataMode != null && detected != state.dataMode)
                    Text("The format for this edit differs from the game's read configuration. Choosing a format does not switch how the game reads saves.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
            state.catalog?.let { catalog ->
                Text("${catalog.heroes.size} heroes · ${catalog.heroes.sumOf { it.skins.size }} skins", style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ model.tab(WorkspaceTabs.characters) }, enabled = !state.busy) { Text("Hero tools") }
                    OutlinedButton({ model.tab(WorkspaceTabs.items) }, enabled = !state.busy) { Text("Item tools") }
                }
                OutlinedButton({ model.tab(WorkspaceTabs.weapons) }, enabled = !state.busy) { Text("Weapon tools") }
            }
        } } }
        item { Panel(title = "Find game version", help = HelpTopics.discovery) {
            if (state.discovering) {
                val progress = state.discoveryProgress
                Text("Checked ${progress.checked} / ${progress.total} apps · found ${state.candidates.size} candidates", style = MaterialTheme.typography.bodySmall)
                OutlinedButton(model::cancelDiscovery, modifier = Modifier.testTag("cancel-discovery")) { Text("Cancel search") }
            } else {
                Text("If no channel is found at first, all installed apps are scanned. Found versions are kept for quick switching later; the original version is always available.", style = MaterialTheme.typography.bodySmall)
                OutlinedButton(model::discover, enabled = !state.busy, modifier = Modifier.fillMaxWidth().testTag("discover-games")) { Text("Scan all game versions") }
            }
            if (state.candidates.isNotEmpty() || state.discovering || state.discoveryProgress.checked > 0) Text(state.discoveryMessage, style = MaterialTheme.typography.bodySmall)
        } }
        items(state.candidates, key = { it.packageName }) { candidate -> Panel(title = candidate.label.takeUnless { it == candidate.packageName } ?: "Game versions found",
            help = HelpTopic("Version info", "${candidate.version}\n${candidate.packageName}\n${candidate.evidence.joinToString(" · ")}")) {
            Text(candidate.version, style = MaterialTheme.typography.bodySmall)
            val selected = candidate.packageName == state.packageName
            OutlinedButton({ model.packageName(candidate.packageName) }, enabled = !state.busy && state.pending.isEmpty() && !selected,
                modifier = Modifier.fillMaxWidth().testTag("select-${candidate.packageName}")) {
                Text(if (selected) "Current version selected" else "Select this version")
            }
        } }
    }
}

@Composable internal fun SaveDataModePicker(selected: SaveDataMode?, enabled: Boolean, onSelect: (SaveDataMode) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SaveDataMode.entries.forEach { mode ->
            FilterChip(selected = selected == mode, onClick = { onSelect(mode) }, enabled = enabled,
                label = { Column {
                    Text(mode.label)
                    Text(mode.extension, style = MaterialTheme.typography.labelMedium)
                } },
                modifier = Modifier.weight(1f).testTag("save-data-mode-${mode.name.lowercase()}"))
        }
    }
}
