package com.example.soul_knight_save_editor.unlock

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

@Composable internal fun WeaponSkinContent(state: AssistantState, mode: AssistantMode, modifier: Modifier,
    onSaves: () -> Unit, onPreview: () -> Unit, onConsent: () -> Unit, onBackups: () -> Unit,
    onSelect: (WeaponSkinSelection) -> Unit) {
    var query by rememberSaveable(state.packageName, state.catalog?.account) { mutableStateOf("") }
    var selectedOnly by rememberSaveable { mutableStateOf(false) }
    val choices = state.weaponSkinsFor(mode)
    val inventory = state.weaponSkinInventory
    val visible = inventory?.states.orEmpty().filter { weapon ->
        (weapon.weapon.contains(query, true) || weapon.label.contains(query, true) || weapon.skins.any {
            it.id.contains(query, true) || it.label.contains(query, true)
        }) && (!selectedOnly || weapon.weapon in choices.current || weapon.skins.any { it.id in choices.unlock })
    }
    Column(modifier) {
        LazyColumn(Modifier.weight(1f).testTag("weapon-skins-list"), verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(bottom = 14.dp)) {
            item { Panel(title = "Weapon skins", help = HelpTopics.weaponSkins) {
                Text(state.weaponSkinMessage)
                Text("Unlocking is set separately from the current skin; existing evolution levels are kept.", style = MaterialTheme.typography.bodySmall)
                if (state.catalog == null) OutlinedButton(onSaves, enabled = !state.busy) { Text("Go to saves") }
                if (inventory != null && inventory.unknownWeapons > 0)
                    Text("Plus ${inventory.unknownWeapons} weapons outside the catalog, kept as-is.", style = MaterialTheme.typography.bodySmall)
                if (!state.personalUseAccepted) TextButton(onConsent) { Text("Confirm personal use first") }
            } }
            item { Status(state) }
            if (state.pending.isNotEmpty()) item { Panel {
                Text("An unfinished write-back exists. Restore it first")
                Button(onBackups, enabled = !state.busy) { Text("Go to Backup & Restore") }
            } }
            if (state.catalog != null && mode == AssistantMode.QUICK) item {
                Panel(title = "Batch unlock", help = HelpTopics.weaponSkins) {
                    CheckLine("Unlock all confirmed weapon skins", choices.unlockAll, !state.busy && inventory != null,
                        { onSelect(WeaponSkinSelection(unlockAll = it)) })
                    Text("Keeps the skin currently used by each weapon. To change skins, pick them one by one in Expert Mode.", style = MaterialTheme.typography.bodySmall)
                }
            }
            if (state.catalog != null && mode == AssistantMode.EXPERT && inventory != null) {
                item { Panel(title = "Search and select", help = HelpTopics.weaponSkins) {
                    OutlinedTextField(query, { query = it }, label = { Text("Weapon or skin name or ID") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("weapon-skin-search"))
                    CheckLine("Only show pending changes", selectedOnly, !state.busy) { selectedOnly = it }
                    Text("${visible.size} matching weapons · ${choices.unlock.size} skins to unlock · ${choices.current.size} to reskin")
                    TextButton({ onSelect(choices.copy(unlock = choices.unlock + visible.filter { it.error == null }
                        .flatMap { weapon -> weapon.skins.filter { it.id !in weapon.unlocked }.map { it.id } })) }, enabled = !state.busy) {
                        Text("Unlock all skins in the search results")
                    }
                    TextButton({ onSelect(WeaponSkinSelection()) }, enabled = !state.busy) { Text("Clear skin page draft") }
                } }
                items(visible, key = { "weapon-skin-${it.weapon}" }) { weapon ->
                    WeaponSkinCard(weapon, choices, state.busy, onSelect)
                }
            }
        }
        PendingEdits(state, mode, onPreview)
    }
}

@Composable private fun WeaponSkinCard(weapon: WeaponSkinState, choices: WeaponSkinSelection, busy: Boolean,
    onSelect: (WeaponSkinSelection) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    fun label(index: Int?): String = if (index == 0) "Original skin" else
        weapon.skins.firstOrNull { it.index == index }?.let { "${it.label} (index ${it.index})" } ?: "Unverified index $index (kept)"
    Panel(title = weapon.label, help = HelpTopic(weapon.label, "${HelpTopics.weaponSkins.text}\n\nWeapon ID: ${weapon.weapon}")) {
        if (weapon.error != null) Text(weapon.error, color = MaterialTheme.colorScheme.error)
        else {
            Text("Current: ${label(weapon.current)}")
            choices.current[weapon.weapon]?.let { Text("Will use: ${label(it)}", color = MaterialTheme.colorScheme.primary) }
            weapon.skins.forEach { skin ->
                val unlocked = skin.id in weapon.unlocked
                CheckLine("${skin.label} · Rarity ${skin.rarity} · Index ${skin.index}${if (unlocked) " · Unlocked" else ""}",
                    unlocked || skin.id in choices.unlock, !busy && !unlocked) { checked ->
                    val current = if (!checked && choices.current[weapon.weapon] == skin.index) choices.current - weapon.weapon else choices.current
                    onSelect(choices.copy(unlock = if (checked) choices.unlock + skin.id else choices.unlock - skin.id, current = current))
                }
            }
            Box {
                OutlinedButton({ menu = true }, enabled = !busy) { Text("Choose current skin") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(text = { Text("Original skin (index 0)") }, onClick = {
                        menu = false; onSelect(choices.copy(current = choices.current + (weapon.weapon to 0)))
                    })
                    weapon.skins.forEach { skin ->
                        val available = skin.id in weapon.unlocked || skin.id in choices.unlock
                        DropdownMenuItem(text = { Text("${skin.label} · Rarity ${skin.rarity}${if (available) "" else " · Select to unlock first"}") }, enabled = available,
                            onClick = { menu = false; onSelect(choices.copy(current = choices.current + (weapon.weapon to skin.index))) })
                    }
                }
            }
            val highest = WeaponSkinEngine.highestAvailable(weapon, choices)
            TextButton({ onSelect(choices.copy(current = choices.current + (weapon.weapon to highest!!))) }, enabled = !busy && highest != null) {
                Text("Use the highest available rarity")
            }
            if (weapon.weapon in choices.current || weapon.skins.any { it.id in choices.unlock }) TextButton({
                onSelect(choices.copy(unlock = choices.unlock - weapon.skins.map { it.id }.toSet(), current = choices.current - weapon.weapon))
            }, enabled = !busy) { Text("Discard this weapon's skin draft") }
        }
    }
}
