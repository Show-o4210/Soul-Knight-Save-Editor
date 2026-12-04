package com.example.soul_knight_save_editor.unlock

import kotlinx.serialization.json.*

data class WeaponSkinSelection(val unlockAll: Boolean = false, val unlock: Set<String> = emptySet(),
    val current: Map<String, Int> = emptyMap()) {
    val hasChanges get() = unlockAll || unlock.isNotEmpty() || current.isNotEmpty()
}

data class WeaponSkinState(val weapon: String, val label: String, val skins: List<WeaponSkinDefinition>,
    val current: Int?, val unlocked: Set<String>, val missing: Boolean, val level: Int?, val error: String? = null)

data class WeaponSkinInventory(val version: Int, val root: JsonObject, val states: List<WeaponSkinState>, val unknownWeapons: Int)
data class WeaponSkinPatch(val bytes: ByteArray, val root: JsonObject, val changes: List<String>)

/** DES-iambo or native Rijndael shard. Unlocking never changes evolution level or the current skin. */
object WeaponSkinEngine {
    private fun number(record: JsonObject, field: String): Int {
        val value = (record[field] as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull
        require(value != null && value >= 0) { "$field is not a non-negative integer; this weapon will not be changed" }
        return value
    }
    fun inspect(bytes: ByteArray, itemBytes: ByteArray): WeaponSkinInventory {
        val version = ItemEngine.inspect(itemBytes).getValue("AppVersion").jsonPrimitive.int
        val definitions = WeaponSkinCatalog.forVersion(version)
        val root = try { ItemCodec.decode(bytes) }
            catch (error: Exception) { throw IllegalArgumentException("The weapon skin shard could not be decoded with the known format", error) }
        val weapons = requireNotNull(root["weapons"] as? JsonObject) { "No weapons skin records were found; no changes can be made" }
        val groups = definitions.groupBy { it.weapon }
        val states = groups.map { (id, skins) ->
            val missing = id !in weapons
            runCatching {
                if (missing) WeaponSkinState(id, skins.first().weaponLabel, skins, 0, emptySet(), true, 0)
                else {
                    val record = requireNotNull(weapons[id] as? JsonObject) { "The weapon record is not an object" }
                    val name = record["Name"] as? JsonPrimitive
                    require(name?.isString == true && name.content == id) { "Name does not match the weapon ID" }
                    val level = number(record, "Level")
                    val current = number(record, "CurrentSkinIndex")
                    val unlocked = requireNotNull(record["UnlockedSkins"] as? JsonArray) { "UnlockedSkins is not a list" }
                    require(unlocked.all { it is JsonPrimitive && it.isString && it.content.startsWith("${id}_s_") &&
                        it.content.removePrefix("${id}_s_").let { suffix -> suffix.isNotEmpty() && suffix.all { c -> c in '0'..'9' } } }) {
                        "UnlockedSkins contains an unknown format or skins from another weapon"
                    }
                    WeaponSkinState(id, skins.first().weaponLabel, skins, current, unlocked.map { it.jsonPrimitive.content }.toSet(), false, level)
                }
            }.getOrElse { error -> WeaponSkinState(id, skins.first().weaponLabel, skins, null, emptySet(), missing, null,
                error.message ?: "Record format is unknown") }
        }
        return WeaponSkinInventory(version, root, states, weapons.keys.count { it !in groups })
    }

    /** Explicit UI action only; ties retain the current skin, otherwise use the lowest known index. */
    fun highestAvailable(state: WeaponSkinState, selection: WeaponSkinSelection): Int? {
        if (state.error != null) return null
        val available = state.skins.filter { selection.unlockAll || it.id in state.unlocked || it.id in selection.unlock }
        val highest = available.maxOfOrNull { it.rarity } ?: return null
        val best = available.filter { it.rarity == highest }
        val current = selection.current[state.weapon] ?: state.current
        return best.firstOrNull { it.index == current }?.index ?: best.minOf { it.index }
    }

    fun edit(bytes: ByteArray, itemBytes: ByteArray, selection: WeaponSkinSelection): WeaponSkinPatch {
        require(selection.hasChanges) { "Select a weapon skin operation first" }
        val inventory = inspect(bytes, itemBytes)
        val definitions = inventory.states.flatMap { it.skins }.associateBy { it.id }
        val states = inventory.states.associateBy { it.weapon }
        require(selection.unlock.all { it in definitions }) { "Cannot unlock a weapon skin outside the current version's catalog" }
        require(selection.current.keys.all { it in states }) { "Cannot set a skin for an unknown weapon" }
        val unlock = if (selection.unlockAll) definitions.keys else selection.unlock
        val targets = (unlock.map { definitions.getValue(it).weapon } + selection.current.keys).toSet()
        val weapons = inventory.root.getValue("weapons").jsonObject.toMutableMap()
        val changes = mutableListOf<String>()
        targets.forEach { id ->
            val state = states.getValue(id)
            require(state.error == null) { "${state.label}: ${state.error}" }
            val record = (weapons[id] as? JsonObject)?.toMutableMap() ?: linkedMapOf(
                "Name" to JsonPrimitive(id), "Level" to JsonPrimitive(0),
                "CurrentSkinIndex" to JsonPrimitive(0), "UnlockedSkins" to JsonArray(emptyList()))
            val skins = record.getValue("UnlockedSkins").jsonArray.toMutableList()
            var changed = false
            state.skins.filter { it.id in unlock && it.id !in state.unlocked }.forEach { skin ->
                skins += JsonPrimitive(skin.id)
                changes += "${state.label} · ${skin.label} [${skin.id}]: unlock"
                changed = true
            }
            record["UnlockedSkins"] = JsonArray(skins)
            selection.current[id]?.let { index ->
                val skin = if (index == 0) null else state.skins.singleOrNull { it.index == index }
                require(index == 0 || skin != null) { "The skin index for ${state.label} has not been verified" }
                require(skin == null || JsonPrimitive(skin.id) in skins) { "Unlock ${skin!!.label} first, or check Unlock for it as well" }
                if (index != state.current) {
                    record["CurrentSkinIndex"] = JsonPrimitive(index)
                    changes += "${state.label} [$id]: current skin ${state.current} → $index (${skin?.label ?: "original skin"})"
                    changed = true
                }
            }
            if (changed) weapons[id] = JsonObject(record)
        }
        val root = JsonObject(inventory.root + ("weapons" to JsonObject(weapons)))
        val result = if (root == inventory.root) bytes else ItemCodec.encode(root, bytes)
        val checked = inspect(result, itemBytes)
        targets.forEach { id ->
            val state = checked.states.single { it.weapon == id }
            require(state.error == null && state.unlocked.containsAll(unlock.filter { definitions.getValue(it).weapon == id }) &&
                (selection.current[id] == null || selection.current[id] == state.current)) { "Weapon skin encoding re-verification failed" }
        }
        return WeaponSkinPatch(result, root, changes)
    }
}
