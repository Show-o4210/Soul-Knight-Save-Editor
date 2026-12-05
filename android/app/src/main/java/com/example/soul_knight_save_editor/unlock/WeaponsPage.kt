package com.example.soul_knight_save_editor.unlock

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable internal fun WeaponsPage(model: AssistantModel, mode: AssistantMode, modifier: Modifier) {
    WeaponContent(model.state, mode, modifier, { model.tab(WorkspaceTabs.saves) }, model::weapons,
        model::preview, model::requestConsent, { model.page(AssistantPage.BACKUPS) }, model::expertWeapons, model::weaponSkins,
        model::weaponEvolution, model::mythic)
}

@Composable internal fun WeaponContent(state: AssistantState, mode: AssistantMode, modifier: Modifier = Modifier,
    onSaves: () -> Unit, onSelect: (Boolean) -> Unit, onPreview: () -> Unit, onConsent: () -> Unit, onBackups: () -> Unit,
    onExpert: (WeaponChoices) -> Unit = {}, onSkins: (WeaponSkinSelection) -> Unit = {},
    onEvolution: (WeaponEvolutionSelection) -> Unit = {}, onMythic: (MythicSelection) -> Unit = {}) {
    var section by rememberSaveable { mutableStateOf(0) }
    Column(modifier) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FilterChip(section == 0, { section = 0 }, label = { Text("Obtain count") }, modifier = Modifier.testTag("weapon-counts-tab"))
            FilterChip(section == 1, { section = 1 }, label = { Text("Weapon skins") }, modifier = Modifier.testTag("weapon-skins-tab"))
            FilterChip(section == 2, { section = 2 }, label = { Text("Weapon evolution") }, modifier = Modifier.testTag("weapon-evolution-tab"))
            FilterChip(section == 3, { section = 3 }, label = { Text("Mythic weapons") }, modifier = Modifier.testTag("mythic-weapons-tab"))
        }
        when (section) {
            1 -> WeaponSkinContent(state, mode, Modifier.weight(1f), onSaves, onPreview, onConsent, onBackups, onSkins)
            2, 3 -> Column(Modifier.weight(1f)) {
                LazyColumn(Modifier.weight(1f).testTag("weapon-upgrades-list"), verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(bottom = 14.dp)) {
                    item { Status(state) }
                    if (state.catalog == null) item { Panel {
                        Text("Load a save first.")
                        OutlinedButton(onSaves, enabled = !state.busy) { Text("Go to saves") }
                    } }
                    if (state.pending.isNotEmpty()) item { Panel {
                        Text("An unfinished write-back exists. Restore it first")
                        Button(onBackups, enabled = !state.busy) { Text("Go to Backup & Restore") }
                    } }
                    item {
                        if (section == 2) WeaponEvolutionContent(state.weaponEvolutionInventory, state.weaponEvolutionFor(mode),
                            mode, state.busy, state.weaponEvolutionMessage, onEvolution)
                        else MythicContent(state.mythicInventory, state.mythicFor(mode), mode, state.busy, state.mythicMessage, onMythic)
                    }
                    if (!state.personalUseAccepted) item { TextButton(onConsent) { Text("Confirm personal use first") } }
                }
                PendingEdits(state, mode, onPreview)
            }
            else -> WeaponObtainContent(state, mode, Modifier.weight(1f), onSaves, onSelect, onPreview, onConsent, onBackups, onExpert)
        }
    }
}

@Composable private fun WeaponObtainContent(state: AssistantState, mode: AssistantMode, modifier: Modifier,
    onSaves: () -> Unit, onSelect: (Boolean) -> Unit, onPreview: () -> Unit, onConsent: () -> Unit, onBackups: () -> Unit,
    onExpert: (WeaponChoices) -> Unit) {
    var query by rememberSaveable(state.packageName, state.catalog?.account) { mutableStateOf("") }
    var selectedOnly by rememberSaveable { mutableStateOf(false) }
    var batch by rememberSaveable(state.packageName, state.catalog?.account) { mutableStateOf("") }
    val choices = state.expertWeapons
    val future = state.itemRoot?.let(ItemEngine::isFuture) == true
    val visible = state.weaponStates.filter { (it.id.contains(query, true) || WeaponCatalog.names[it.id].orEmpty().contains(query, true)) &&
        (!selectedOnly || it.id in choices.marked || !choices.incrementText[it.id].isNullOrBlank()) }
    Column(modifier) {
        LazyColumn(Modifier.weight(1f).testTag("weapons-list"), verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(bottom = 14.dp)) {
            item { Panel(title = "Weapons", help = HelpTopics.weapons) {
                if (state.catalog == null) {
                    Text("Load a save first.")
                    OutlinedButton(onSaves, enabled = !state.busy) { Text("Go to saves") }
                }
            } }
            item { Status(state) }
            if (state.pending.isNotEmpty()) item { Panel {
                Text("An unfinished write-back exists. Restore it first", fontWeight = FontWeight.Bold)
                Button(onBackups, enabled = !state.busy) { Text("Go to Backup & Restore") }
            } }
            if (state.catalog != null && mode == AssistantMode.QUICK) item { Panel(title = "Obtain count", help = HelpTopics.weapons) {
                Text(state.weaponMessage, style = MaterialTheme.typography.bodySmall)
                CheckLine(if (future) "Detected weapon obtain counts +8" else "All weapons: obtain count +8", state.choices.weapons(mode),
                    !state.busy && (state.weaponInfo?.total ?: 0) > 0, onSelect)
                if (!state.personalUseAccepted) TextButton(onConsent) { Text("Confirm personal use first") }
            } }
            if (state.catalog != null && mode == AssistantMode.EXPERT) {
                item { Panel(title = "Pick items one by one", help = HelpTopics.expert) {
                    Text(state.weaponMessage)
                    OutlinedTextField(query, { query = it }, label = { Text("Weapon name or ID") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    CheckLine("Only show selected / filled increments", selectedOnly, true) { selectedOnly = it }
                    Text("${visible.size} matching items · ${choices.marked.size} batch selections · ${choices.incrementText.count { ItemChoices.parseAmount(it.value)?.let { n -> n > 0 } == true }} to increase")
                    Row {
                        TextButton({ onExpert(choices.copy(marked = choices.marked + visible.filter { it.count != null }.map { it.id })) }, enabled = !state.busy) { Text("Select search results") }
                        TextButton({ onExpert(WeaponChoices()) }, enabled = !state.busy) { Text("Clear weapon page draft") }
                    }
                    NumberInput(batch, "Increment for selected weapons", !state.busy) { batch = it }
                    Row {
                        TextButton({ onExpert(choices.copy(incrementText = choices.incrementText + choices.marked.associateWith { "8" })) }, enabled = !state.busy && choices.marked.isNotEmpty()) { Text("Set to +8") }
                        TextButton({ onExpert(choices.copy(incrementText = choices.incrementText + choices.marked.associateWith { batch })) }, enabled = !state.busy && choices.marked.isNotEmpty() && ItemChoices.parseAmount(batch) != null) { Text("Use custom increment") }
                    }
                    if (!state.personalUseAccepted) TextButton(onConsent) { Text("Confirm personal use first") }
                } }
                items(visible, key = { it.id }) { weapon -> Panel(title = WeaponCatalog.names[weapon.id] ?: weapon.id, help = HelpTopic("Weapon obtain count", "${HelpTopics.weapons.text}\n\nWeapon ID: ${weapon.id}")) {
                    Text(weapon.error ?: "Current ${weapon.count}${if (weapon.missing) " (not obtained yet)" else ""}")
                    CheckLine("Include in batch increment", weapon.id in choices.marked, !state.busy && weapon.count != null) {
                        onExpert(choices.copy(marked = if (it) choices.marked + weapon.id else choices.marked - weapon.id))
                    }
                    NumberInput(choices.incrementText[weapon.id].orEmpty(), "Increment this time", !state.busy && weapon.count != null) {
                        onExpert(choices.copy(incrementText = choices.incrementText + (weapon.id to it)))
                    }
                    if (!choices.incrementText[weapon.id].isNullOrBlank() || weapon.id in choices.marked)
                        TextButton({ onExpert(choices.copy(marked = choices.marked - weapon.id, incrementText = choices.incrementText - weapon.id)) }, enabled = !state.busy) { Text("Discard this item's draft") }
                } }
            }
        }
        PendingEdits(state, mode, onPreview)
    }
}
