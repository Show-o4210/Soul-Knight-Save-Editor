package com.example.soul_knight_save_editor.unlock

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*

private fun ItemChoices.isSelected(key: ItemKey) = key in marked || key in actions.selected ||
    !amountText[key].isNullOrBlank() || !incrementText[key].isNullOrBlank()

private fun itemValue(root: JsonObject, entry: ItemDefinition): String = runCatching {
    when (entry.kind) {
        ItemKind.QUANTITY, ItemKind.AMOUNT, ItemKind.TAPE -> ItemEngine.quantity(root, entry.key).toString()
        ItemKind.BLUEPRINT -> (root[entry.key.field] as? JsonObject)?.get(entry.key.id)?.toString() ?: "No record yet"
        ItemKind.FACILITY -> if ((root["itemUnlock"] as? JsonArray)?.contains(JsonPrimitive(entry.key.id)) == true) "Added" else "No record yet"
        ItemKind.JEWELRY -> (root["jewelryData"] as? JsonObject)?.get(entry.key.id)?.jsonObject?.get("durability")?.toString() ?: "No record yet"
    }
}.getOrDefault("Unknown format")

@Composable internal fun ItemsPage(model: AssistantModel, mode: AssistantMode, modifier: Modifier) {
    val state = model.state
    val root = state.itemRoot
    val choices = state.itemsFor(mode)
    fun update(next: ItemChoices) = if (mode == AssistantMode.QUICK) model.items(next) else model.expertItems(next)
    var query by rememberSaveable(state.packageName, state.catalog?.account) { mutableStateOf("") }
    var group by rememberSaveable { mutableStateOf("All") }
    var onlySelected by rememberSaveable { mutableStateOf(false) }
    var batch by rememberSaveable(state.packageName, state.catalog?.account) { mutableStateOf("") }
    val future = root?.let(ItemEngine::isFuture) == true
    val entries = remember(root) { if (root != null && future) ItemEngine.existingEntries(root) else ItemCatalog.entries }
    val quantityGroups = remember(root) { root?.let(ItemDrafts::groupsFor).orEmpty() }
    val categories = remember(entries) { listOf("All") + entries.map { it.group }.distinct() }
    val selectedGroup = group.takeIf { it in categories } ?: "All"
    val visible = entries.filter { (selectedGroup == "All" || it.group == selectedGroup) &&
        (it.label.contains(query, true) || it.key.id.contains(query, true)) && (!onlySelected || choices.isSelected(it.key)) }
    Column(modifier) {
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 14.dp)) {
            item { Panel(title = "Items", help = HelpTopics.items) {
                Text(state.itemMessage)
                if (state.catalog == null) OutlinedButton({ model.tab(WorkspaceTabs.saves) }, enabled = !state.busy) { Text("Go to save scanning") }
                if (!state.personalUseAccepted) TextButton(model::requestConsent) { Text("Confirm personal use first") }
            } }
            item { Status(state) }
            if (root != null && mode == AssistantMode.QUICK) {
                if (!future) item { Panel(title = "Quick actions", help = HelpTopics.items) {
                    val actions = choices.actions
                    CheckLine("Set all tapes to 1", actions.tapes, !state.busy) { update(choices.copy(actions = actions.copy(tapes = it))) }
                    CheckLine("Research all blueprints", actions.blueprints, !state.busy) { update(choices.copy(actions = actions.copy(blueprints = it))) }
                    CheckLine("Complete facility list", actions.facilities, !state.busy) { update(choices.copy(actions = actions.copy(facilities = it))) }
                    CheckLine("Refill and charge jewelry", actions.jewelry, !state.busy) { update(choices.copy(actions = actions.copy(jewelry = it))) }
                } }
                items(quantityGroups.entries.toList(), key = { "group-${it.key}" }) { (name, entries) -> Panel(title = "$name · ${entries.size} items", help = HelpTopics.quantity) {
                    val delta = choices.actions.increments[entries.first().key] ?: 0
                    Text("Each item: $delta to add")
                    Row {
                        Button({ model.itemGroup(name) }, enabled = !state.busy) { Text("+1000 each") }
                        TextButton({ model.itemGroup(name, true) }, enabled = !state.busy && delta >= 1000) { Text("Undo once") }
                    }
                } }
                items(entries.filter { it.kind == ItemKind.AMOUNT }, key = { it.key.id }) { entry -> Panel(title = entry.label, help = HelpTopic(entry.label, "${HelpTopics.quantity.text}\n\nItem ID: ${entry.key.field}.${entry.key.id}")) {
                    Text("Current ${itemValue(root, entry)}")
                    NumberInput(choices.amountText[entry.key].orEmpty(), "Target quantity (leave blank to keep)", !state.busy) {
                        update(choices.copy(amountText = choices.amountText + (entry.key to it)))
                    }
                } }
            }
            if (root != null && mode == AssistantMode.EXPERT) {
                item { Panel(title = "Pick items one by one", help = HelpTopics.expert) {
                    OutlinedTextField(query, { query = it }, label = { Text("Display name or internal ID") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        categories.forEach { name ->
                            FilterChip(selectedGroup == name, { group = name }, label = { Text(name) })
                        }
                    }
                    CheckLine("Only show selected / filled parameters", onlySelected, true) { onlySelected = it }
                    Text("${visible.size} matching items · ${choices.actions.selected.size} to unlock · ${choices.marked.size} batch quantity selections")
                    Row {
                        TextButton({
                            val numeric = visible.filter { it.kind in setOf(ItemKind.QUANTITY, ItemKind.AMOUNT) }.map { it.key }
                            val unlocks = visible.filter { it.kind !in setOf(ItemKind.QUANTITY, ItemKind.AMOUNT) }.map { it.key }
                            update(choices.copy(marked = choices.marked + numeric, actions = choices.actions.copy(selected = choices.actions.selected + unlocks)))
                        }, enabled = !state.busy) { Text("Select current results") }
                        TextButton({ update(ItemChoices()) }, enabled = !state.busy) { Text("Clear item page draft") }
                    }
                    NumberInput(batch, "Batch value (checked quantity items only)", !state.busy) { batch = it }
                    Row {
                        TextButton({
                            val amount = requireNotNull(ItemChoices.parseAmount(batch))
                            update(choices.copy(amountText = choices.amountText + choices.marked.associateWith { amount.toString() },
                                incrementText = choices.incrementText - choices.marked))
                        }, enabled = !state.busy && choices.marked.isNotEmpty() && ItemChoices.parseAmount(batch) != null) { Text("Set target quantity") }
                        TextButton({
                            val delta = requireNotNull(ItemChoices.parseAmount(batch))
                            update(choices.copy(incrementText = choices.incrementText + choices.marked.associateWith { delta.toString() },
                                amountText = choices.amountText - choices.marked))
                        }, enabled = !state.busy && choices.marked.isNotEmpty() && choices.marked.all { ItemCatalog.byKey[it]?.kind == ItemKind.QUANTITY } && ItemChoices.parseAmount(batch) != null) { Text("Set increment") }
                    }
                } }
                items(visible, key = { "${it.key.field}/${it.key.id}" }) { entry -> Panel(title = entry.label, help = HelpTopic(entry.label, "${if (entry.kind in setOf(ItemKind.QUANTITY, ItemKind.AMOUNT)) HelpTopics.quantity.text else HelpTopics.items.text}\n\nItem ID: ${entry.key.field}.${entry.key.id}")) {
                    Text("Current ${itemValue(root, entry)}", style = MaterialTheme.typography.labelSmall)
                    val numeric = entry.kind in setOf(ItemKind.QUANTITY, ItemKind.AMOUNT)
                    if (numeric) {
                        CheckLine("Include in batch quantity", entry.key in choices.marked, !state.busy) {
                            update(choices.copy(marked = if (it) choices.marked + entry.key else choices.marked - entry.key))
                        }
                        NumberInput(choices.amountText[entry.key].orEmpty(), "Target quantity", !state.busy) {
                            update(choices.copy(amountText = choices.amountText + (entry.key to it), incrementText = choices.incrementText - entry.key))
                        }
                        if (entry.kind == ItemKind.QUANTITY) NumberInput(choices.incrementText[entry.key].orEmpty(), "Increment", !state.busy) {
                            update(choices.copy(incrementText = choices.incrementText + (entry.key to it), amountText = choices.amountText - entry.key))
                        }
                    } else CheckLine(when (entry.kind) {
                        ItemKind.TAPE -> "Set to 1"; ItemKind.BLUEPRINT -> "Complete research"
                        ItemKind.FACILITY -> "Add to facility list"; else -> "Refill / charge to 100"
                    }, entry.key in choices.actions.selected, !state.busy) {
                        update(choices.copy(actions = choices.actions.copy(selected = if (it) choices.actions.selected + entry.key else choices.actions.selected - entry.key)))
                    }
                    if (choices.isSelected(entry.key)) TextButton({ update(choices.copy(marked = choices.marked - entry.key,
                        actions = choices.actions.copy(selected = choices.actions.selected - entry.key),
                        amountText = choices.amountText - entry.key, incrementText = choices.incrementText - entry.key)) }, enabled = !state.busy) { Text("Discard this item's draft") }
                } }
            }
        }
        PendingEdits(state, mode, model::preview)
    }
}

@Composable internal fun NumberInput(text: String, label: String, enabled: Boolean, onChange: (String) -> Unit) {
    OutlinedTextField(text, onChange, label = { Text(label) }, singleLine = true, enabled = enabled,
        isError = text.isNotBlank() && ItemChoices.parseAmount(text) == null,
        supportingText = { if (text.isNotBlank() && ItemChoices.parseAmount(text) == null) Text("Enter an integer from 0 to 2147483647") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
}
