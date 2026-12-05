package com.example.soul_knight_save_editor.unlock

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

data class HelpTopic(val title: String, val text: String)
object HelpTopics {
    val saves = HelpTopic("Load and refresh saves", "Save and fully quit the game first, choose the game version you want to edit, then load the save. If the assistant detects that the selected game is still running in the foreground or background, it stops save operations and asks you to quit; it will not close the game for you. It also stops when the process state cannot be confirmed—check the message and try again.\n\nAfter you choose an account, its file location is remembered for this session. Preview re-reads the current content; after applying or restoring, it refreshes automatically so you can keep editing. Refreshing clears pending selections. Keep the game closed during operations; if files change, load the save again.\n\nUse Find again when the file location changes; switching versions clears the old target and drafts. You need to load the save again after restarting the app.")
    val discovery = HelpTopic("Scan game versions", "The original version is provided by default. Tap Switch game version to choose a saved channel; the list and your last choice are kept, so you don't need to re-enter the package name after a restart. Saves from different package names are not merged.\n\nIf no channel is found at first, scan all installed apps. Scanning only checks local files; it does not close the game or modify saves. Versions it finds are saved automatically but not switched to. You only need to add a package name manually once.\n\nLoading only handles the currently selected package name and Android user; if the game's main or child process is still running, you are asked to quit first. Switching clears the old save and drafts, so you must load again. Finding a version does not mean every feature is compatible.")
    val roles = HelpTopic("Heroes and skills", "Only checked items are changed, and nothing is written until you preview.\n\nHeroes below level 7 are raised to 7; higher existing levels are kept. Skills only unlock entries that already exist in the save; unknown skills are not created.\n\nAfter switching to Relock, original lock values are restored first from backups for the same game, Android user, and account. If no original is available, only verified applicable references are used; entries with unknown lock values are skipped. Base heroes, base skins, and base skills are kept; if content currently in use is affected, it falls back to the base entry, and the preview lists it. Relocking requires XML and game.data to match, and does not reset levels or other progress.")
    val pets = HelpTopic("Pet unlock", "Only unlocks pets that already exist in the current account's save. Uses the verified 8.6.0 / 8.7.0 list, including the 8.7 Fish Chips King; Hide is not handled yet.\n\nIf two pet records exist, they are checked and modified together; missing pet keys are not added.")
    val items = HelpTopic("Item changes", "Only the confirmed item list is handled. Tapes are set to 1, blueprints have their research completed, facilities are added to the list, and jewelry is completed and charged to 100.\n\nExisting jewelry wear relations, blueprints, and runes are kept. Unconfirmed or excluded content such as event materials is not changed. The item catalog currently supports game ${ItemCatalog.SUPPORTED_VERSION_NAMES}.")
    val quantity = HelpTopic("Quantity and increase", "In Quick Mode, each click adds 1000 to every item in this category; each undo subtracts 1000 from the pending increase. Clicks only change the draft.\n\nIn Expert Mode, target quantity means set the quantity to that value; increase means add to the current quantity. A target of 0 clears the quantity; an increase of 0 or blank leaves it unchanged. The quantity range is 0 to 2147483647.")
    val weapons = HelpTopic("Weapon obtain count", "This increases the weapon obtain count recorded by the game. Once the required count is reached, ordinary weapons meet the corresponding forging condition; for weapons that also need blueprints, tech, or other conditions, the game still decides those.\n\nQuick Mode applies +8 to everything each time; Expert Mode only increases the count for the selected weapons. Weapons in the list with no record start at 0; existing records keep accumulating. Uses object2ObtainTime and does not change the use count.")
    val weaponSkins = HelpTopic("Weapon skins", "Quick Mode unlocks the verified skins for the current version and keeps the current selection. Expert Mode lets you search and unlock skins one by one, then choose to use the original skin or an unlocked skin; you can prepare unlocks and skin changes at the same time.\n\nQuality and index are different fields; quality values come from the game config. Only Use highest available quality picks automatically, including skins unlocked by the current selection; ties keep the current selection. Index 0 is the original skin.\n\nSkin operations do not change evolution levels, fragments, shop records, or draw records. Use the Weapon Evolution tab for evolution. Records outside the catalog are kept; skins are not guessed by name or highest index.")
    val expert = HelpTopic("Item-by-item and bulk operations", "Search by name or ID and filter by category. Checking a quantity entry only adds it to the bulk operation; you still need to enter parameters. Checking unlock entries such as tapes or blueprints adds them to pending changes directly.\n\nBulk buttons replace the draft parameters of the selected entries. Drafts are kept when you switch pages, Quick and Expert Mode drafts are stored separately, and only the current mode is included in the preview.")
    val backups = HelpTopic("Backup & restore", "A backup is created automatically before every change and manual restore. You can also back up the current save, import a ZIP created by this tool, export backups, or rename them. Names start at save#0 and increase by one by default, with no limit; you can set a per-game retention limit in Settings, and the oldest backup is deleted when it is exceeded.\n\nBefore backing up current game files, restoring, or recovering an unfinished transaction, save and fully quit the game. Operations stop if it is still running or its state cannot be confirmed. You can still configure, view, and export existing backups.\n\nRestoring overwrites later progress in the files covered by the backup. Legacy-format restores set existing read switches to 0; modern-format restores use the original values from the backup and do not force them to 0. Only backups from the same game and Android user are accepted. Unfinished transactions are still recovered by the original rules and do not overwrite changes outside the transaction.\n\nBackups include .data, .data.new, and native temporary recovery shards, and do not delete files outside the backup. The current target files must exist. In-app backups that are not exported are lost when the assistant is uninstalled; external copies are yours to manage and are not affected by automatic cleanup.")
}

@Composable internal fun HelpButton(topic: HelpTopic) {
    var visible by remember(topic) { mutableStateOf(false) }
    IconButton({ visible = true }, modifier = Modifier.size(40.dp).semantics { contentDescription = "${topic.title} help" }) {
        Text("?", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
    }
    if (visible) AlertDialog(onDismissRequest = { visible = false }, title = { Text(topic.title) },
        text = { Text(topic.text, Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState())) },
        confirmButton = { TextButton({ visible = false }) { Text("Got it") } })
}

@Composable internal fun FeatureTitle(title: String, help: HelpTopic?) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        if (help != null) HelpButton(help)
    }
}
