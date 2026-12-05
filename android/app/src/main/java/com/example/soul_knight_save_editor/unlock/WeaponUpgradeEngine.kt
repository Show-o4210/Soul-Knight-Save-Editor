package com.example.soul_knight_save_editor.unlock

import kotlinx.serialization.json.*

data class WeaponEvolutionSelection(val allMax: Boolean = false, val levels: Map<String, Int> = emptyMap()) {
    val hasChanges get() = allMax || levels.isNotEmpty()
}
data class WeaponEvolutionState(val definition: WeaponEvolutionDefinition, val level: Int?, val missing: Boolean,
    val error: String? = null)
data class WeaponEvolutionInventory(val version: Int, val root: JsonObject, val states: List<WeaponEvolutionState>,
    val unknownWeapons: Int)
data class WeaponUpgradePatch(val bytes: ByteArray, val root: JsonObject, val changes: List<String>)

/** Editing evolution and skins is composable: only Level changes on an existing record. */
object WeaponEvolutionEngine {
    fun inspect(bytes: ByteArray, itemBytes: ByteArray): WeaponEvolutionInventory {
        val version = ItemEngine.inspect(itemBytes).getValue("AppVersion").jsonPrimitive.int
        val definitions = WeaponEvolutionCatalog.forVersion(version)
        val root = ItemCodec.decode(bytes)
        val weapons = requireNotNull(root["weapons"] as? JsonObject) { "No weapons evolution records were found" }
        val states = definitions.map { definition ->
            val missing = definition.id !in weapons
            runCatching {
                if (missing) WeaponEvolutionState(definition, 0, true)
                else {
                    val record = requireNotNull(weapons[definition.id] as? JsonObject) { "The weapon record is not an object" }
                    val name = record["Name"] as? JsonPrimitive
                    require(name?.isString == true && name.content == definition.id) { "Name does not match the weapon ID" }
                    val level = nonnegative(record, "Level")
                    nonnegative(record, "CurrentSkinIndex")
                    val skins = requireNotNull(record["UnlockedSkins"] as? JsonArray) { "UnlockedSkins is not a list" }
                    require(skins.all { it is JsonPrimitive && it.isString && it.content.startsWith("${definition.id}_s_") &&
                        it.content.removePrefix("${definition.id}_s_").let { suffix -> suffix.isNotEmpty() && suffix.all { c -> c in '0'..'9' } } }) {
                        "UnlockedSkins contains an unknown format or skins from another weapon"
                    }
                    WeaponEvolutionState(definition, level, false)
                }
            }.getOrElse { WeaponEvolutionState(definition, null, missing, it.message ?: "Weapon evolution record format is unknown") }
        }
        return WeaponEvolutionInventory(version, root, states, weapons.keys.count { id -> definitions.none { it.id == id } })
    }

    fun edit(bytes: ByteArray, itemBytes: ByteArray, selection: WeaponEvolutionSelection): WeaponUpgradePatch {
        require(selection.hasChanges) { "Select a weapon evolution operation first" }
        val inventory = inspect(bytes, itemBytes)
        val states = inventory.states.associateBy { it.definition.id }
        require(selection.levels.keys.all { it in states }) { "Cannot evolve a weapon outside the current version's catalog" }
        require(selection.levels.all { (id, level) -> level in 0..states.getValue(id).definition.maxLevel }) {
            "Regular weapons support only confirmed evolution levels 0 / 1"
        }
        val targets = (if (selection.allMax) states.mapValues { it.value.definition.maxLevel } else emptyMap()).toMutableMap()
        selection.levels.forEach { (id, level) -> targets[id] = maxOf(targets[id] ?: 0, level) }
        val weapons = inventory.root.getValue("weapons").jsonObject.toMutableMap()
        val changes = mutableListOf<String>()
        targets.forEach { (id, target) ->
            val state = states.getValue(id)
            require(state.error == null) { "${state.definition.label}: ${state.error}" }
            val old = requireNotNull(state.level)
            // Both batch and individual operations preserve higher values, including historical edits.
            if (target > old) {
                val record = (weapons[id] as? JsonObject)?.toMutableMap() ?: linkedMapOf(
                    "Name" to JsonPrimitive(id), "CurrentSkinIndex" to JsonPrimitive(0), "UnlockedSkins" to JsonArray(emptyList()))
                record["Level"] = JsonPrimitive(target)
                weapons[id] = JsonObject(record)
                changes += "${state.definition.label} [$id]: evolution level $old → $target"
            }
        }
        val root = JsonObject(inventory.root + ("weapons" to JsonObject(weapons)))
        val result = if (root == inventory.root) bytes else ItemCodec.encode(root, bytes)
        val checked = inspect(result, itemBytes).states.associateBy { it.definition.id }
        targets.forEach { (id, target) -> require(checked.getValue(id).level == maxOf(states.getValue(id).level!!, target)) {
            "Weapon evolution encoding re-verification failed"
        } }
        return WeaponUpgradePatch(result, root, changes)
    }

    private fun nonnegative(record: JsonObject, field: String): Int = requireNotNull(
        (record[field] as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull?.takeIf { it >= 0 }) {
        "$field is not a non-negative integer"
    }
}

data class MythicSelection(val unlockAll: Boolean = false, val maxAll: Boolean = false, val unlock: Set<Int> = emptySet(),
    val levels: Map<Int, Int> = emptyMap()) {
    val hasChanges get() = unlockAll || maxAll || unlock.isNotEmpty() || levels.isNotEmpty()
}
data class MythicState(val definition: MythicDefinition, val level: Int?, val missing: Boolean, val error: String? = null) {
    val unlocked get() = level?.let { it >= 0 } == true
}
data class MythicInventory(val version: Int, val root: JsonObject, val states: List<MythicState>, val unknownWeapons: Int)

object MythicEngine {
    fun inspect(itemBytes: ByteArray): MythicInventory {
        val root = ItemEngine.inspect(itemBytes)
        val version = root.getValue("AppVersion").jsonPrimitive.int
        val definitions = MythicCatalog.forVersion(version)
        val records = (root["mythicWeapons"] ?: JsonArray(emptyList())) as? JsonArray
            ?: throw IllegalArgumentException("mythicWeapons is not a list and cannot be modified")
        val ids = records.map { entry ->
            val record = requireNotNull(entry as? JsonObject) { "The mythic weapon list contains a non-object record" }
            requireNotNull((record["id"] as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull?.takeIf { it >= 0 }) {
                "The mythic weapon id is not a non-negative integer and cannot be modified"
            }
        }
        val states = definitions.map { definition ->
            val positions = ids.indices.filter { ids[it] == definition.id }
            if (positions.isEmpty()) MythicState(definition, -1, true)
            else runCatching {
                require(positions.size == 1) { "Duplicate mythic weapon id; no changes will be made" }
                val record = records[positions.single()].jsonObject
                val level = requireNotNull((record["level"] as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull) {
                    "level is not an integer"
                }
                require(level >= -1) { "level is below the known locked value of -1" }
                MythicState(definition, level, false)
            }.getOrElse { MythicState(definition, null, false, it.message ?: "Mythic weapon record format is unknown") }
        }
        return MythicInventory(version, root, states, ids.count { id -> definitions.none { it.id == id } })
    }

    fun edit(itemBytes: ByteArray, selection: MythicSelection): WeaponUpgradePatch {
        require(selection.hasChanges) { "Select a mythic weapon operation first" }
        val inventory = inspect(itemBytes)
        val states = inventory.states.associateBy { it.definition.id }
        require((selection.unlock + selection.levels.keys).all { it in states }) { "Cannot modify a mythic weapon id outside the catalog" }
        require(selection.levels.all { (id, level) -> level in 0..states.getValue(id).definition.maxLevel }) {
            "Enter a mythic weapon target level from 0 to 3; 0 means base unlock"
        }
        val targets = linkedMapOf<Int, Int>()
        if (selection.unlockAll) states.keys.forEach { targets[it] = 0 }
        selection.unlock.forEach { targets[it] = 0 }
        if (selection.maxAll) states.forEach { (id, state) -> targets[id] = state.definition.maxLevel }
        selection.levels.forEach { (id, level) -> targets[id] = maxOf(targets[id] ?: 0, level) }
        val records = ((inventory.root["mythicWeapons"] ?: JsonArray(emptyList())) as JsonArray).toMutableList()
        val positions = records.mapIndexed { index, entry -> entry.jsonObject.getValue("id").jsonPrimitive.int to index }.toMap()
        val changes = mutableListOf<String>()
        targets.forEach { (id, target) ->
            val state = states.getValue(id)
            require(state.error == null) { "${state.definition.label}: ${state.error}" }
            val old = requireNotNull(state.level)
            if (target > old) {
                val position = positions[id]
                val record: MutableMap<String, JsonElement> = if (position == null) linkedMapOf("id" to JsonPrimitive(id)) else records[position].jsonObject.toMutableMap()
                record["level"] = JsonPrimitive(target)
                if (position == null) records += JsonObject(record) else records[position] = JsonObject(record)
                changes += "${state.definition.label} [${state.definition.weapon} / id=$id]: ${if (old < 0) "Locked" else "Level $old"} → level $target"
            }
        }
        val root = if (changes.isEmpty()) inventory.root else JsonObject(inventory.root + ("mythicWeapons" to JsonArray(records)))
        val result = if (root == inventory.root) itemBytes else ItemCodec.encode(root, itemBytes)
        val checked = inspect(result).states.associateBy { it.definition.id }
        targets.forEach { (id, target) -> require(checked.getValue(id).level == maxOf(states.getValue(id).level!!, target)) {
            "Mythic weapon encoding re-verification failed"
        } }
        return WeaponUpgradePatch(result, root, changes)
    }
}
