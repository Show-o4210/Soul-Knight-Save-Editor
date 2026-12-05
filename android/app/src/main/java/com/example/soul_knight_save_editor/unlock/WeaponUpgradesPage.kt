package com.example.soul_knight_save_editor.unlock

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

@Composable internal fun WeaponEvolutionContent(inventory: WeaponEvolutionInventory?, choices: WeaponEvolutionSelection,
    mode: AssistantMode, busy: Boolean, message: String, onSelect: (WeaponEvolutionSelection) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var selectedOnly by rememberSaveable { mutableStateOf(false) }
    var count by rememberSaveable(query, selectedOnly) { mutableIntStateOf(20) }
    val visible = inventory?.states.orEmpty().filter {
        (it.definition.id.contains(query, true) || it.definition.label.contains(query, true)) &&
            (!selectedOnly || choices.allMax || it.definition.id in choices.levels)
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Panel(title = "Weapon evolution") {
            Text(message)
            Text("Confirmed normal weapons evolve once: level 0 → 1. Current skins and higher existing levels are kept, and no materials are deducted.",
                style = MaterialTheme.typography.bodySmall)
            if (inventory != null) Text("${inventory.states.size} evolvable weapons · entries outside the catalog are kept as-is")
            if (mode == AssistantMode.QUICK) {
                CheckLine("Evolve all confirmed weapons", choices.allMax, !busy && inventory != null) {
                    onSelect(WeaponEvolutionSelection(allMax = it))
                }
            }
        }
        if (mode == AssistantMode.EXPERT && inventory != null) {
            Panel(title = "Search and select") {
                OutlinedTextField(query, { query = it }, singleLine = true, label = { Text("Weapon name or ID") },
                    modifier = Modifier.fillMaxWidth().testTag("weapon-evolution-search"))
                CheckLine("Only show pending evolutions", selectedOnly, !busy) { selectedOnly = it }
                Text("${visible.size} matching weapons · ${choices.levels.size} to set")
                TextButton({ onSelect(choices.copy(levels = choices.levels + visible.filter { it.error == null && it.level == 0 }
                    .associate { it.definition.id to it.definition.maxLevel })) }, enabled = !busy) { Text("Evolve search results") }
                TextButton({ onSelect(WeaponEvolutionSelection()) }, enabled = !busy) { Text("Clear evolution page draft") }
            }
            visible.take(count).forEach { weapon ->
                val definition = weapon.definition
                key(definition.id) {
                    Panel(title = definition.label) {
                        Text(definition.id, style = MaterialTheme.typography.bodySmall)
                        if (weapon.error != null) Text(weapon.error, color = MaterialTheme.colorScheme.error)
                        else {
                            Text(if (weapon.level == 0) "Current: not evolved${if (weapon.missing) " (no record)" else ""}"
                                else "Current: evolved (level ${weapon.level}, kept)")
                            CheckLine("Complete evolution (level 1)", weapon.level!! > 0 || definition.id in choices.levels,
                                !busy && weapon.level == 0) { checked ->
                                onSelect(choices.copy(levels = if (checked) choices.levels + (definition.id to definition.maxLevel)
                                    else choices.levels - definition.id))
                            }
                        }
                    }
                }
            }
            if (visible.size > count) OutlinedButton({ count += 20 }, enabled = !busy) { Text("Show 20 more") }
        }
    }
}

@Composable internal fun MythicContent(inventory: MythicInventory?, choices: MythicSelection, mode: AssistantMode,
    busy: Boolean, message: String, onSelect: (MythicSelection) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var selectedOnly by rememberSaveable { mutableStateOf(false) }
    val visible = inventory?.states.orEmpty().filter {
        (it.definition.weapon.contains(query, true) || it.definition.label.contains(query, true) ||
            it.definition.id.toString() == query) && (!selectedOnly || choices.unlockAll || choices.maxAll ||
            it.definition.id in choices.unlock || it.definition.id in choices.levels)
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Panel(title = "Mythic weapons") {
            Text(message)
            Text("Basic unlock is level 0; upgrades range from level 1 to 3. Upgrading includes unlocking; existing higher levels and records outside the catalog are kept.",
                style = MaterialTheme.typography.bodySmall)
            if (inventory != null) Text("${inventory.states.size} confirmed mythic weapons · obtain counts set separately")
            if (mode == AssistantMode.QUICK) {
                CheckLine("Basic unlock all (level 0)", choices.unlockAll, !busy && inventory != null) {
                    onSelect(choices.copy(unlockAll = it))
                }
                CheckLine("Raise all to level 3 (includes unlock)", choices.maxAll, !busy && inventory != null) {
                    onSelect(choices.copy(maxAll = it))
                }
            }
        }
        if (mode == AssistantMode.EXPERT && inventory != null) {
            Panel(title = "Search and select") {
                OutlinedTextField(query, { query = it }, singleLine = true, label = { Text("Mythic weapon name or ID") },
                    modifier = Modifier.fillMaxWidth().testTag("mythic-weapon-search"))
                CheckLine("Only show pending changes", selectedOnly, !busy) { selectedOnly = it }
                Text("${visible.size} matching weapons · ${(choices.unlock + choices.levels.keys).size} to change")
                TextButton({ onSelect(choices.copy(unlock = choices.unlock + visible.filter { it.error == null && !it.unlocked }
                    .map { it.definition.id })) }, enabled = !busy) { Text("Basic unlock search results") }
                TextButton({ onSelect(choices.copy(levels = choices.levels + visible.filter { it.error == null }
                    .associate { it.definition.id to it.definition.maxLevel })) }, enabled = !busy) { Text("Raise search results to level 3") }
                TextButton({ onSelect(MythicSelection()) }, enabled = !busy) { Text("Clear mythic page draft") }
            }
            visible.forEach { weapon -> key(weapon.definition.id) { MythicCard(weapon, choices, busy, onSelect) } }
        }
    }
}

@Composable private fun MythicCard(weapon: MythicState, choices: MythicSelection, busy: Boolean, onSelect: (MythicSelection) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val definition = weapon.definition
    Panel(title = definition.label) {
        Text("${definition.weapon} · id=${definition.id}", style = MaterialTheme.typography.bodySmall)
        if (weapon.error != null) Text(weapon.error, color = MaterialTheme.colorScheme.error)
        else {
            Text(if (weapon.unlocked) "Current: level ${weapon.level}" else "Current: locked")
            val target = choices.levels[definition.id] ?: if (definition.id in choices.unlock) 0 else null
            if (target != null) Text("To set: level $target${if (weapon.level!! > target) " (a higher level already exists and will be kept)" else ""}",
                color = MaterialTheme.colorScheme.primary)
            CheckLine("Basic unlock", weapon.unlocked || definition.id in choices.unlock || definition.id in choices.levels,
                !busy && !weapon.unlocked) { checked ->
                onSelect(choices.copy(unlock = if (checked) choices.unlock + definition.id else choices.unlock - definition.id,
                    levels = if (checked) choices.levels else choices.levels - definition.id))
            }
            Box {
                OutlinedButton({ menu = true }, enabled = !busy && weapon.level!! < definition.maxLevel) { Text("Choose target level") }
                DropdownMenu(menu, { menu = false }) {
                    (0..definition.maxLevel).forEach { level ->
                        DropdownMenuItem(text = { Text(if (level == 0) "Level 0 (basic unlock)" else "Level $level (includes unlock)") },
                            enabled = weapon.level!! <= level, onClick = {
                                menu = false; onSelect(choices.copy(levels = choices.levels + (definition.id to level)))
                            })
                    }
                }
            }
            if (target != null) TextButton({ onSelect(choices.copy(unlock = choices.unlock - definition.id,
                levels = choices.levels - definition.id)) }, enabled = !busy) { Text("Discard this weapon's mythic draft") }
        }
    }
}
