package com.example.soul_knight_save_editor.unlock

import kotlinx.serialization.json.*

/** Bind a shard by its account filename, never by its position or by a default-file fallback. */
object EditEngine {
    fun itemAccount(path: String): String? = SaveLayout.account(path, SaveSource.ITEM)
    fun statisticAccount(path: String): String? = SaveLayout.account(path, SaveSource.STATISTIC)
    fun weaponSkinAccount(path: String): String? = SaveLayout.account(path, SaveSource.WEAPON_SKINS)
    fun accounts(snapshot: SaveSnapshot): List<String> {
        val prefs = snapshot.prefs?.let { UnlockEngine.accounts(it.bytes) }.orEmpty()
        val items = snapshot.items.mapNotNull { itemAccount(it.path) }
        val statistics = snapshot.statistics.mapNotNull { statisticAccount(it.path) }
        val skins = snapshot.weaponSkins.mapNotNull { weaponSkinAccount(it.path) }
        val named = (prefs + items + statistics + skins).filter(String::isNotEmpty).distinct().sorted()
        return if (named.isNotEmpty()) named else (prefs + items + statistics + skins).distinct()
    }
    fun item(snapshot: SaveSnapshot, account: String): SaveFile? {
        require(account in accounts(snapshot)) { "The account is not in the scan results" }
        return preferred(snapshot, account, snapshot.items.filter { itemAccount(it.path) == account }, "Items", ItemCodec::decode)
    }
    fun statistic(snapshot: SaveSnapshot, account: String): SaveFile? {
        require(account in accounts(snapshot)) { "The account is not in the scan results" }
        return preferred(snapshot, account, snapshot.statistics.filter { statisticAccount(it.path) == account }, "Statistics", StatisticCodec::decode)
    }
    fun weaponInfo(snapshot: SaveSnapshot, account: String): WeaponInfo {
        val file = requireNotNull(statistic(snapshot, account)) { "No statistics save corresponds to the selected account" }
        val item = requireNotNull(item(snapshot, account)) { "The item shard for the same account is needed to verify the weapon catalog version" }
        return WeaponEngine.info(WeaponEngine.inspect(file.bytes, item.bytes))
    }
    fun weaponStates(snapshot: SaveSnapshot, account: String): List<WeaponState> = WeaponEngine.states(WeaponEngine.inspect(
        requireNotNull(statistic(snapshot, account)).bytes, requireNotNull(item(snapshot, account)).bytes))
    fun weaponSkinFile(snapshot: SaveSnapshot, account: String): SaveFile? {
        require(account in accounts(snapshot)) { "The account is not in the scan results" }
        return preferred(snapshot, account, snapshot.weaponSkins.filter { weaponSkinAccount(it.path) == account }, "Weapon skins", ItemCodec::decode)
    }
    /** One physical shard may have a legacy and a modern encoding. Other locations stay ambiguous. */
    private fun variants(files: List<SaveFile>, label: String): List<SaveFile> {
        require(files.size <= 2 && files.map { it.path.removeSuffix(".new") }.distinct().size <= 1 &&
            files.map { it.path }.distinct().size == files.size) { "Multiple ${label} saves exist for the same account; no automatic selection" }
        return files.sortedBy { it.path.endsWith(".new") }
    }
    private fun preferred(snapshot: SaveSnapshot, account: String, files: List<SaveFile>, label: String,
        decode: (ByteArray) -> JsonObject): SaveFile? {
        val choices = variants(files, label)
        if (choices.size < 2) return choices.singleOrNull()
        val mode = snapshot.prefs?.let { ReadingFlagScope.readingMode(UnlockEngine.prefs(it.bytes), account) }
            ?: ReadingFlagScope.Mode.UNKNOWN
        return when (mode) {
            ReadingFlagScope.Mode.LEGACY -> choices.first()
            ReadingFlagScope.Mode.MODERN -> choices.last()
            ReadingFlagScope.Mode.UNKNOWN -> {
                require(decode(choices.first().bytes) == decode(choices.last().bytes)) {
                    "The old and new ${label} shards differ, and the current account's format reading mode cannot be determined; automatic selection stopped"
                }
                choices.last()
            }
        }
    }
    private fun hasModernSource(snapshot: SaveSnapshot, account: String) =
        snapshot.items.any { itemAccount(it.path) == account && it.path.endsWith(".data.new") } ||
            snapshot.statistics.any { statisticAccount(it.path) == account && it.path.endsWith(".data.new") } ||
            snapshot.weaponSkins.any { weaponSkinAccount(it.path) == account && it.path.endsWith(".data.new") }
    fun weaponSkinInventory(snapshot: SaveSnapshot, account: String): WeaponSkinInventory = WeaponSkinEngine.inspect(
        requireNotNull(weaponSkinFile(snapshot, account)) { "No weapon skin shard corresponds to this account" }.bytes,
        requireNotNull(item(snapshot, account)) { "The item shard for the same account is needed to verify the weapon skin catalog version" }.bytes)
    fun weaponEvolutionInventory(snapshot: SaveSnapshot, account: String): WeaponEvolutionInventory = WeaponEvolutionEngine.inspect(
        requireNotNull(weaponSkinFile(snapshot, account)) { "No weapon evolution shard corresponds to this account" }.bytes,
        requireNotNull(item(snapshot, account)) { "The item shard for the same account is needed to verify the weapon evolution catalog version" }.bytes)
    fun mythicInventory(snapshot: SaveSnapshot, account: String): MythicInventory = MythicEngine.inspect(
        requireNotNull(item(snapshot, account)) { "No item save corresponds to this account" }.bytes)
    fun hasCharacters(selection: UnlockSelection) = selection.heroes.isNotEmpty() || selection.skins.isNotEmpty() || selection.hasProgress || selection.pets || selection.petIds.isNotEmpty()

    fun preview(snapshot: SaveSnapshot, account: String, characters: UnlockSelection, items: ItemSelection, weapons: Boolean = false,
        dataMode: SaveDataMode? = null): SavePlan {
        return preview(snapshot, account, characters, items, WeaponSelection(allPlusEight = weapons), dataMode = dataMode)
    }
    fun preview(snapshot: SaveSnapshot, account: String, characters: UnlockSelection, items: ItemSelection, weapons: WeaponSelection,
        weaponSkins: WeaponSkinSelection = WeaponSkinSelection(),
        evolution: WeaponEvolutionSelection = WeaponEvolutionSelection(), mythic: MythicSelection = MythicSelection(),
        relockScope: RelockScope? = null, relockOriginals: List<RelockOriginal> = emptyList(),
        dataMode: SaveDataMode? = null): SavePlan {
        require(account in accounts(snapshot)) { "The account is not in the scan results" }
        val selectedSnapshot = dataMode?.select(snapshot) ?: snapshot
        if (dataMode != null) {
            fun needItem() = require(selectedSnapshot.items.any { itemAccount(it.path) == account }) {
                "No ${dataMode.extension} item save found. Switch formats or load again"
            }
            if (items.hasChanges || mythic.hasChanges || weapons.hasChanges || weaponSkins.hasChanges || evolution.hasChanges) needItem()
            if (weapons.hasChanges) require(selectedSnapshot.statistics.any { statisticAccount(it.path) == account }) {
                "No ${dataMode.extension} statistics save found. Switch formats or load again"
            }
            if (weaponSkins.hasChanges || evolution.hasChanges) require(selectedSnapshot.weaponSkins.any { weaponSkinAccount(it.path) == account }) {
                "No ${dataMode.extension} weapon evolution save found. Switch formats or load again"
            }
        }
        if (characters.relock) require(!characters.levels && characters.levelHeroes.isEmpty() && !characters.pets && characters.petIds.isEmpty()) {
            "Re-locking handles only heroes, skins, and skills; levels and pets are not included in this operation"
        }
        require(hasCharacters(characters) || items.hasChanges || weapons.hasChanges || weaponSkins.hasChanges || evolution.hasChanges || mythic.hasChanges) { "Select what you want to change first" }
        val outputs = linkedMapOf<String, ByteArray>()
        val changes = mutableListOf<String>()
        val sections = linkedMapOf<String, List<String>>()
        val preserveReadingFlags = dataMode?.preserveReadingFlags ?: hasModernSource(selectedSnapshot, account)
        if (hasCharacters(characters)) {
            val prefs = requireNotNull(selectedSnapshot.prefs) { "No recognizable hero XML" }
            if (characters.heroes.isNotEmpty() || characters.skins.isNotEmpty() || characters.hasProgress) {
                val patch = if (characters.relock) {
                    val scope = requireNotNull(relockScope) { "Load the save again to verify the re-lock source" }
                    require(scope.packageName == selectedSnapshot.packageName && scope.user == selectedSnapshot.user) { "The re-lock source does not match the current game" }
                    RelockEngine.patch(selectedSnapshot.game?.bytes, prefs.bytes, account, scope, relockOriginals, characters,
                        preserveReadingFlags = preserveReadingFlags)
                } else UnlockEngine.unlock(selectedSnapshot.game?.bytes, prefs.bytes, account, characters,
                    preserveReadingFlags = preserveReadingFlags)
                outputs[prefs.path] = patch.prefs
                selectedSnapshot.game?.let { outputs[it.path] = requireNotNull(patch.game) }
                changes += patch.changes
            }
            if (characters.pets || characters.petIds.isNotEmpty()) {
                val patch = PetEngine.unlock(selectedSnapshot.game?.let { outputs[it.path] ?: it.bytes }, outputs[prefs.path] ?: prefs.bytes, account, if (characters.pets) null else characters.petIds,
                    preserveReadingFlags = preserveReadingFlags)
                outputs[prefs.path] = patch.prefs
                selectedSnapshot.game?.let { outputs[it.path] = requireNotNull(patch.game) }
                changes += patch.changes
            }
        }
        sections["Heroes"] = changes.toList()
        val itemStart = changes.size
        if (items.hasChanges) {
            val file = requireNotNull(item(selectedSnapshot, account)) { "No item save corresponds to the selected account" }
            val patch = ItemEngine.edit(file.bytes, items)
            outputs[file.path] = patch.bytes
            changes += patch.changes
        }
        sections["Items"] = changes.drop(itemStart)
        val mythicStart = changes.size
        if (mythic.hasChanges) {
            val file = requireNotNull(item(selectedSnapshot, account)) { "No item save corresponds to the selected account" }
            val patch = MythicEngine.edit(outputs[file.path] ?: file.bytes, mythic)
            outputs[file.path] = patch.bytes
            changes += patch.changes
        }
        sections["Mythic weapons"] = changes.drop(mythicStart)
        if (items.hasChanges || mythic.hasChanges) {
            val file = requireNotNull(item(selectedSnapshot, account))
            val itemRoot = ItemCodec.decode(outputs[file.path] ?: file.bytes)
            val future = ItemEngine.isFuture(itemRoot)
            // Apply increments once against the preferred shard. Existing companion encodings
            // receive the resulting amounts, rather than adding to their possibly stale counts.
            val companionSelection = items.copy(increments = emptyMap(), amounts = items.amounts +
                items.increments.keys.associateWith { ItemEngine.quantity(itemRoot, it) })
            fun patchCompanion(bytes: ByteArray): ByteArray {
                var result = bytes
                if (items.hasChanges) {
                    val companionRoot = ItemCodec.decode(bytes)
                    val selection = if (future || ItemEngine.isFuture(companionRoot)) {
                        val existing = ItemEngine.existingEntries(companionRoot).map { it.key }.toSet()
                        ItemSelection(amounts = companionSelection.amounts.filterKeys { it in existing })
                    } else companionSelection
                    if (selection.hasChanges) result = ItemEngine.edit(result, selection).bytes
                }
                if (mythic.hasChanges) result = MythicEngine.edit(result, mythic).bytes
                return result
            }
            selectedSnapshot.items.filter { itemAccount(it.path) == account && it.path != file.path }.forEach { companion ->
                val updated = patchCompanion(companion.bytes)
                if (!updated.contentEquals(companion.bytes)) {
                    outputs[companion.path] = updated
                    val sync = "Sync item shard for the same account: ${companion.path.substringAfterLast('/')}"
                    changes += sync
                    val section = if (mythic.hasChanges) "Mythic weapons" else "Items"
                    sections[section] = sections[section].orEmpty() + sync
                }
            }
            selectedSnapshot.game?.let { game ->
                // itemData is optional. Parsing this object does not require legacy role/skin structures.
                val root = Json.parseToJsonElement(UnlockEngine.utf8(UnlockEngine.xor(outputs[game.path] ?: game.bytes))).jsonObject
                if ("itemData" in root) {
                    val originals = snapshot.items.filter { itemAccount(it.path) == account }.map { ItemCodec.decode(it.bytes) }
                    require(accounts(snapshot).size == 1 && root["itemData"] in originals) {
                        "The item mirror in game.data does not match the current account; nothing will be written"
                    }
                    val mirrorRoot = ItemCodec.decode(patchCompanion(ItemCodec.encode(root.getValue("itemData").jsonObject)))
                    if (root["itemData"] != mirrorRoot) {
                        val updated = JsonObject(root + ("itemData" to mirrorRoot))
                        outputs[game.path] = UnlockEngine.xor(updated.toString().toByteArray(Charsets.UTF_8))
                        val mirror = "Sync the existing game.data item mirror"
                        changes += mirror
                        val section = if (mythic.hasChanges) "Mythic weapons" else "Items"
                        sections[section] = sections[section].orEmpty() + mirror
                    }
                }
            }
        }
        val weaponStart = changes.size
        if (weapons.hasChanges) {
            val file = requireNotNull(statistic(selectedSnapshot, account)) { "No statistics save corresponds to the selected account" }
            val item = requireNotNull(item(selectedSnapshot, account)) { "The item shard for the same account is needed to verify the weapon catalog version" }
            val patch = WeaponEngine.edit(file.bytes, item.bytes, weapons)
            outputs[file.path] = patch.bytes
            changes += patch.changes
            val resultingCounters = patch.root.getValue("object2ObtainTime").jsonObject
            val selected = if (weapons.allPlusEight) patch.updatedIds.filter(WeaponCatalog::isWeaponId).toSet()
                else patch.updatedIds
            selectedSnapshot.statistics.filter { statisticAccount(it.path) == account && it.path != file.path }.forEach { companion ->
                val matchingItem = selectedSnapshot.items.firstOrNull {
                    itemAccount(it.path) == account && it.path.endsWith(".new") == companion.path.endsWith(".new")
                }
                val inventory = WeaponEngine.inspect(companion.bytes, item.bytes,
                    restrictToExisting = matchingItem != null && matchingItem.path != item.path &&
                        ItemEngine.isFuture(ItemCodec.decode(matchingItem.bytes)))
                val root = inventory.root
                val counts = root.getValue("object2ObtainTime").jsonObject.toMutableMap()
                val targets = if (inventory.existingOnly) selected.intersect(inventory.ids) else selected
                targets.forEach { id ->
                    val old = counts[id]
                    require(old == null || old is JsonPrimitive && !old.isString && old.intOrNull?.let { it >= 0 } == true) {
                        "The companion statistics record for $id has an unknown format; nothing will be written"
                    }
                    counts[id] = resultingCounters.getValue(id)
                }
                val updated = StatisticCodec.encode(JsonObject(root + ("object2ObtainTime" to JsonObject(counts))), companion.bytes)
                if (!updated.contentEquals(companion.bytes)) {
                    outputs[companion.path] = updated
                    changes += "Sync statistics shard for the same account: ${companion.path.substringAfterLast('/')}"
                }
            }
        }
        sections["Weapons"] = changes.drop(weaponStart)
        val skinStart = changes.size
        if (weaponSkins.hasChanges) {
            val file = requireNotNull(weaponSkinFile(selectedSnapshot, account)) { "No weapon skin shard corresponds to this account" }
            val item = requireNotNull(item(selectedSnapshot, account)) { "The item shard for the same account is needed to verify the weapon skin catalog version" }
            val patch = WeaponSkinEngine.edit(file.bytes, item.bytes, weaponSkins)
            outputs[file.path] = patch.bytes
            changes += patch.changes
            val definitions = WeaponSkinCatalog.forVersion(ItemEngine.inspect(item.bytes).getValue("AppVersion").jsonPrimitive.int)
            val requiredSkins = weaponSkins.current.mapNotNull { (weapon, index) ->
                if (index == 0) null else definitions.single { it.weapon == weapon && it.index == index }.id
            }
            val companionSelection = weaponSkins.copy(unlock = weaponSkins.unlock + requiredSkins)
            selectedSnapshot.weaponSkins.filter { weaponSkinAccount(it.path) == account && it.path != file.path }.forEach { companion ->
                // A current-only selection may already be owned in the modern shard but absent
                // from the stale legacy shard. Carry its verified unlock dependency as well.
                val updated = WeaponSkinEngine.edit(companion.bytes, item.bytes, companionSelection)
                outputs[companion.path] = updated.bytes
                if (!updated.bytes.contentEquals(companion.bytes)) changes += "Sync weapon skin shard for the same account: ${companion.path.substringAfterLast('/')}"
            }
        }
        sections["Weapon skins"] = changes.drop(skinStart)
        val evolutionStart = changes.size
        if (evolution.hasChanges) {
            val file = requireNotNull(weaponSkinFile(selectedSnapshot, account)) { "No weapon evolution shard corresponds to this account" }
            val item = requireNotNull(item(selectedSnapshot, account)) { "The item shard for the same account is needed to verify the weapon evolution catalog version" }
            val patch = WeaponEvolutionEngine.edit(outputs[file.path] ?: file.bytes, item.bytes, evolution)
            outputs[file.path] = patch.bytes
            changes += patch.changes
            selectedSnapshot.weaponSkins.filter { weaponSkinAccount(it.path) == account && it.path != file.path }.forEach { companion ->
                val updated = WeaponEvolutionEngine.edit(outputs[companion.path] ?: companion.bytes, item.bytes, evolution)
                outputs[companion.path] = updated.bytes
                if (!updated.bytes.contentEquals(companion.bytes)) changes += "Sync weapon evolution shard for the same account: ${companion.path.substringAfterLast('/')}"
            }
        }
        sections["Weapon evolution"] = changes.drop(evolutionStart)
        if (!preserveReadingFlags && (hasCharacters(characters) || items.hasChanges || weapons.hasChanges || weaponSkins.hasChanges || evolution.hasChanges || mythic.hasChanges)) selectedSnapshot.prefs?.let { prefs ->
            val current = outputs[prefs.path] ?: prefs.bytes
            val (bytes, flags) = UnlockEngine.localReadingFlags(current, account)
            if (!bytes.contentEquals(current)) outputs[prefs.path] = bytes
            changes += flags
            sections["Read source"] = flags
        }
        return SavePlan(outputs.filter { (path, bytes) -> !selectedSnapshot.files.single { it.path == path }.bytes.contentEquals(bytes) }, changes, sections.filterValues { it.isNotEmpty() })
    }
}
