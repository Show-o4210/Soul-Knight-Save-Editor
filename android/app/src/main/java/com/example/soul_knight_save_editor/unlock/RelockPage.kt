package com.example.soul_knight_save_editor.unlock

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private val relockHelp = HelpTopic("Relock", "Restores the pre-unlock values from this tool's backups first; if no backup is available, only verified lock values matching the current version are used. Base heroes, base skins, and base skills are kept. Entries with unknown lock values or inconsistent mirrors are skipped.\n\nXML and .data mirrors are handled together; if the hero, skin, or skill in use is locked, the preview lists the fallback to base content. Review the preview before applying.")

@Composable internal fun CharacterActionSelector(relock: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Column {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            FilterChip(!relock, { onChange(false) }, enabled = enabled, label = { Text("Unlock") },
                modifier = Modifier.testTag("characters-unlock"))
            FilterChip(relock, { onChange(true) }, enabled = enabled, label = { Text("Relock") },
                modifier = Modifier.testTag("characters-relock"))
        }
        Text("Switching clears the current mode's hero page selections.", style = MaterialTheme.typography.labelSmall)
    }
}

@Composable internal fun RelockCharacterContent(state: AssistantState, mode: AssistantMode, modifier: Modifier = Modifier,
    onRelock: (Boolean) -> Unit, onQuick: (Boolean, Boolean, Boolean) -> Unit,
    onSelect: (UnlockSelection) -> Unit, onPreview: () -> Unit, onSaves: () -> Unit,
    onBackups: () -> Unit, onConsent: () -> Unit) {
    val catalog = state.catalog
    val inventory = state.relockInventory
    val quick = mode == AssistantMode.QUICK
    val selection = state.choices.expert
    var query by rememberSaveable(state.packageName, catalog?.account) { mutableStateOf("") }
    var selectedOnly by rememberSaveable { mutableStateOf(false) }
    var showSkipped by rememberSaveable(state.packageName, catalog?.account) { mutableStateOf(false) }
    val heroes = catalog?.heroes.orEmpty().filter { hero ->
        (hero.label().contains(query, true) || hero.name.contains(query, true)) &&
            (!selectedOnly || hero.index in selection.heroes || selection.skins.any { it.hero == hero.index } ||
                selection.skillIds.any { it.hero == hero.index })
    }
    Column(modifier) {
        LazyColumn(Modifier.weight(1f).testTag("characters-relock-list"), verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(bottom = 14.dp)) {
            item { Panel(title = "Heroes", help = relockHelp) {
                CharacterActionSelector(true, !state.busy, onRelock)
                Text("Restores pre-unlock values first; base content is kept, and entries with unknown lock values are skipped.")
                Text("Syncs XML and .data; if content in use gets locked, it falls back to base content and is listed in the preview.", style = MaterialTheme.typography.bodySmall)
                if (catalog == null) {
                    Text("Load a save first.")
                    OutlinedButton(onSaves, enabled = !state.busy) { Text("Go to saves") }
                }
            } }
            item { Panel(title = "Relock scope", help = relockHelp) {
                Text(state.relockMessage, style = MaterialTheme.typography.bodySmall)
                if (inventory != null) {
                    Text("Can relock: heroes ${inventory.heroes.size} · skins ${inventory.skins.size} · skills ${inventory.skills.size}")
                    if (inventory.skipped.isNotEmpty()) TextButton({ showSkipped = !showSkipped }) {
                        Text(if (showSkipped) "Hide skip details (${inventory.skipped.size})" else "View skip details (${inventory.skipped.size})")
                    }
                }
            } }
            if (showSkipped) items(inventory?.skipped.orEmpty()) { reason -> Panel {
                Text(reason, style = MaterialTheme.typography.bodySmall)
            } }
            if (catalog != null && quick) item { Panel(title = "Batch relock", help = relockHelp) {
                CheckLine("Relock all confirmed heroes", state.choices.quickRoles,
                    !state.busy && inventory?.heroes?.isNotEmpty() == true) {
                    onQuick(it, state.choices.quickSkins, state.choices.quickSkills)
                }
                CheckLine("Relock all confirmed skins", state.choices.quickSkins,
                    !state.busy && inventory?.skins?.isNotEmpty() == true) {
                    onQuick(state.choices.quickRoles, it, state.choices.quickSkills)
                }
                CheckLine("Relock all confirmed skills", state.choices.quickSkills,
                    !state.busy && inventory?.skills?.isNotEmpty() == true) {
                    onQuick(state.choices.quickRoles, state.choices.quickSkins, it)
                }
            } }
            item { Status(state) }
            if (state.pending.isNotEmpty()) item { Panel {
                Text("An unfinished write-back exists. Restore it first", fontWeight = FontWeight.Bold)
                Button(onBackups, enabled = !state.busy) { Text("Go to Backup & Restore") }
            } }
            if (!state.personalUseAccepted) item { TextButton(onConsent) { Text("Confirm personal use first") } }
            if (catalog != null && !quick) {
                item { Panel(title = "Choose what to relock", help = relockHelp) {
                    OutlinedTextField(query, { query = it }, label = { Text("Hero name or ID") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth())
                    CheckLine("Show selected heroes only", selectedOnly, true) { selectedOnly = it }
                    Text("Heroes ${selection.heroes.size} · skins ${selection.skins.size} · skills ${selection.skillIds.size} to relock")
                    TextButton({
                        val ids = heroes.map { it.index }.toSet()
                        onSelect(selection.copy(heroes = selection.heroes + inventory?.heroes.orEmpty().filter { it in ids },
                            skins = selection.skins + inventory?.skins.orEmpty().filter { it.hero in ids },
                            skillIds = selection.skillIds + inventory?.skills.orEmpty().filter { it.hero in ids }))
                    }, enabled = !state.busy && inventory != null) { Text("Select everything relockable in the search results") }
                    TextButton({ onSelect(UnlockSelection(relock = true)) }, enabled = !state.busy) { Text("Clear relock selection") }
                } }
                if (heroes.isEmpty()) item { Panel { Text("No matching entries. Try the hero's internal name or ID.") } }
                items(heroes, key = { "relock-hero-${it.index}" }) { hero ->
                    RelockHeroCard(hero, state, onSelect)
                }
            }
        }
        PendingEdits(state, mode, onPreview)
    }
}

@Composable private fun RelockHeroCard(hero: Hero, state: AssistantState, onSelect: (UnlockSelection) -> Unit) {
    val inventory = state.relockInventory
    val selection = state.choices.expert
    var expanded by rememberSaveable(hero.index) { mutableStateOf(false) }
    Panel(title = hero.label(), help = relockHelp) {
        val canRelockHero = hero.index in inventory?.heroes.orEmpty()
        CheckLine(when {
            hero.index == 0 -> "Base hero kept"
            hero.unlocked != true -> "Hero locked or state unavailable"
            !canRelockHero -> "This hero can't be relocked yet; see skip details"
            else -> "Relock hero"
        }, hero.index in selection.heroes, !state.busy && canRelockHero) {
            onSelect(selection.copy(heroes = if (it) selection.heroes + hero.index else selection.heroes - hero.index))
        }
        val skills = (state.progression.firstOrNull { it.hero == hero.index }?.skills.orEmpty().keys +
            inventory?.skills.orEmpty().filter { it.hero == hero.index }.map { it.skill }).toSortedSet()
        skills.forEach { id ->
            val skill = SkillId(hero.index, id)
            val available = skill in inventory?.skills.orEmpty()
            CheckLine(when {
                id == 0 -> "Skill #0 · base skill kept"
                available -> "Relock skill #$id"
                else -> "Skill #$id · locked or not yet relockable"
            }, skill in selection.skillIds, !state.busy && available) {
                onSelect(selection.copy(skillIds = if (it) selection.skillIds + skill else selection.skillIds - skill))
            }
        }
        TextButton({ expanded = !expanded }) { Text(if (expanded) "Collapse skins" else "Expand skins (${hero.skins.size})") }
        if (expanded) hero.skins.toSortedMap().forEach { (id, value) ->
            val skin = SkinId(hero.index, id)
            val available = skin in inventory?.skins.orEmpty()
            CheckLine(when {
                id == 0 -> "Skin #0 · base skin kept"
                value != 1 -> "Skin #$id · locked"
                available -> "Relock skin #$id"
                else -> "Skin #$id · unknown lock value or mirror unavailable; skipped"
            }, skin in selection.skins, !state.busy && available) {
                onSelect(selection.copy(skins = if (it) selection.skins + skin else selection.skins - skin))
            }
        }
    }
}
