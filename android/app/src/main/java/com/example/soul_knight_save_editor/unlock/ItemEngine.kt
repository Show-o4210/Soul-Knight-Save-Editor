package com.example.soul_knight_save_editor.unlock

import kotlinx.serialization.json.*
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.io.encoding.Base64

data class ItemSelection(
    val tapes: Boolean = false, val blueprints: Boolean = false,
    val facilities: Boolean = false, val jewelry: Boolean = false,
    val increments: Map<ItemKey, Int> = emptyMap(), val amounts: Map<ItemKey, Int> = emptyMap(),
    val selected: Set<ItemKey> = emptySet()
) {
    val hasChanges get() = tapes || blueprints || facilities || jewelry || increments.isNotEmpty() || amounts.isNotEmpty() || selected.isNotEmpty()
}

/** Empty text is an explicit no-op; zero is an intentional absolute amount. */
data class ItemChoices(val actions: ItemSelection = ItemSelection(), val amountText: Map<ItemKey, String> = emptyMap(),
    val incrementText: Map<ItemKey, String> = emptyMap(), val marked: Set<ItemKey> = emptySet()) {
    val valid get() = (amountText.values + incrementText.values).all { it.isBlank() || parseAmount(it) != null } &&
        amountText.filterValues { it.isNotBlank() }.keys.intersect(incrementText.filterValues { it.isNotBlank() }.keys).isEmpty()
    val hasChanges get() = actions.hasChanges || amountText.values.any { it.isNotBlank() } || incrementText.values.any { parseAmount(it)?.let { n -> n > 0 } ?: it.isNotBlank() }
    fun selection(): ItemSelection {
        require(valid) { "Enter an integer from 0 to 2147483647 for the quantity, or leave it blank to keep it unchanged" }
        val amounts = actions.amounts + amountText.filterValues { it.isNotBlank() }.mapValues { parseAmount(it.value)!! }
        val increments = actions.increments + incrementText.filterValues { it.isNotBlank() }.mapValues { parseAmount(it.value)!! }.filterValues { it > 0 }
        require(amounts.keys.intersect(increments.keys).isEmpty()) { "The same item cannot have both a target quantity and an increment" }
        return actions.copy(amounts = amounts, increments = increments)
    }
    companion object {
        fun parseAmount(text: String): Int? = text.takeIf { it.isNotEmpty() && it.all { c -> c in '0'..'9' } }?.toIntOrNull()
    }
}

object ItemDrafts {
    val groups = ItemCatalog.ofKind(ItemKind.QUANTITY).groupBy { it.group }
    fun groupsFor(root: JsonObject): Map<String, List<ItemDefinition>> =
        if (ItemEngine.isFuture(root)) ItemEngine.existingEntries(root).groupBy { it.group } else groups

    /** Compute all targets first; callers publish the new draft only when every target passes. */
    fun step(root: JsonObject, choices: ItemChoices, group: String, undo: Boolean = false): ItemChoices {
        val entries = requireNotNull(groupsFor(root)[group]) { "No items can be changed, or the quantity category is unknown" }
        val deltas = choices.actions.increments.toMutableMap()
        entries.forEach { entry ->
            val delta = (deltas[entry.key] ?: 0).toLong() + if (undo) -1000 else 1000
            require(delta in 0..Int.MAX_VALUE.toLong() && ItemEngine.quantity(root, entry.key).toLong() + delta <= Int.MAX_VALUE) { "The quantity or pending increase for ${entry.label} is out of range; the whole group was not added" }
            if (delta == 0L) deltas.remove(entry.key) else deltas[entry.key] = delta.toInt()
        }
        return choices.copy(actions = choices.actions.copy(increments = deltas))
    }
}

data class ItemPatch(val bytes: ByteArray, val root: JsonObject, val changes: List<String>)

internal fun JsonElement?.nonNegativeInt(): Int? =
    (this as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull?.takeIf { it >= 0 }

object ItemCodec {
    private val key = SecretKeySpec(byteArrayOf(105, 97, 109, 98, 111, 0, 0, 0), "DES")
    private val iv = IvParameterSpec(byteArrayOf(65, 104, 98, 111, 111, 108, 0, 0))
    private fun crypt(mode: Int, bytes: ByteArray) = Cipher.getInstance("DES/CBC/PKCS5Padding").run {
        init(mode, key, ItemCodec.iv); doFinal(bytes)
    }
    private fun decoded(bytes: ByteArray): Pair<JsonObject, ShardEncoding> {
        require(bytes.size in 1..UnlockEngine.MAX_BYTES) { "The item file size is outside the supported range" }
        return try {
            if (hasLegacyBase64Envelope(bytes)) {
                val text = UnlockEngine.utf8(bytes).filterNot { it in "\r\n\t " }
                Json.parseToJsonElement(UnlockEngine.utf8(crypt(Cipher.DECRYPT_MODE, Base64.decode(text)))).jsonObject to ShardEncoding.DES_BASE64
            } else RijndaelCodec.decode(bytes) to ShardEncoding.RIJNDAEL_JSON
        } catch (error: Exception) { throw IllegalArgumentException("The item save could not be decoded with the known format; no changes were made", error) }
    }
    fun decode(bytes: ByteArray): JsonObject = decoded(bytes).first
    fun format(bytes: ByteArray): ShardEncoding = decoded(bytes).second
    fun encode(root: JsonObject): ByteArray {
        val plain = root.toString().toByteArray(Charsets.UTF_8)
        require(plain.size <= UnlockEngine.MAX_BYTES) { "Item data is too large" }
        return Base64.encodeToByteArray(crypt(Cipher.ENCRYPT_MODE, plain)).also {
            require(it.size <= UnlockEngine.MAX_BYTES) { "Item file is too large" }
            require(decode(it) == root) { "Item encoding re-verification failed" }
        }
    }
    /** Preserve the source format and return its exact bytes when no JSON value changed. */
    fun encode(root: JsonObject, originalBytes: ByteArray): ByteArray {
        val (original, encoding) = decoded(originalBytes)
        if (root == original) return originalBytes
        return if (encoding == ShardEncoding.RIJNDAEL_JSON) RijndaelCodec.encode(root) else encode(root)
    }
}

object ItemEngine {
    internal fun version(root: JsonObject): Int? =
        (root["AppVersion"] as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull

    fun isFuture(root: JsonObject): Boolean = ItemCatalog.isFutureVersion(version(root))

    internal fun existingEntries(root: JsonObject): List<ItemDefinition> = ItemCatalog.entries.filter { entry ->
        entry.kind == ItemKind.QUANTITY && (entry.key.field == "materials" || entry.key.field == "tokenTickets") &&
            (root[entry.key.field] as? JsonObject)?.get(entry.key.id).nonNegativeInt() != null
    }

    fun inspect(bytes: ByteArray): JsonObject = ItemCodec.decode(bytes).also { root ->
        val version = version(root)
        require(version in ItemCatalog.SUPPORTED_VERSIONS || ItemCatalog.isFutureVersion(version)) {
            "The current item catalog supports ${ItemCatalog.SUPPORTED_VERSION_NAMES}; this save version has not been verified, so item features are unavailable"
        }
    }
    fun quantity(root: JsonObject, key: ItemKey): Int {
        val field = root[key.field] ?: return 0
        require(field is JsonObject) { "${key.field} structure is unknown; no changes will be made" }
        val value = field[key.id] ?: return 0
        return requireNotNull(value.nonNegativeInt()) { "${key.id} is not a non-negative integer; no changes will be made" }
    }
    fun edit(bytes: ByteArray, selection: ItemSelection): ItemPatch {
        require(selection.hasChanges) { "Select an item operation first" }
        require(selection.increments.keys.intersect(selection.amounts.keys).isEmpty()) { "The same item cannot have both a target quantity and an increment" }
        selection.selected.forEach { key -> require(ItemCatalog.byKey[key]?.kind in setOf(ItemKind.TAPE, ItemKind.BLUEPRINT, ItemKind.FACILITY, ItemKind.JEWELRY)) { "Unlocking is not supported for this item" } }
        fun chosen(kind: ItemKind, all: Boolean) = ItemCatalog.ofKind(kind).filter { all || it.key in selection.selected }
        val original = inspect(bytes)
        if (isFuture(original)) {
            require(!(selection.tapes || selection.blueprints || selection.facilities || selection.jewelry) && selection.selected.isEmpty()) {
                "New saves currently support changing only existing known materials and vouchers"
            }
            val allowed = existingEntries(original).map { it.key }.toSet()
            require((selection.increments.keys + selection.amounts.keys).all { it in allowed }) {
                "The selected item in the new save has no known valid quantity record; no changes will be made"
            }
        }
        val result = original.toMutableMap()
        val changes = mutableListOf<String>()
        fun objectField(field: String): MutableMap<String, JsonElement> {
            val value = result[field] ?: return linkedMapOf()
            require(value is JsonObject) { "$field structure is unknown; no changes will be made" }
            return value.toMutableMap()
        }
        fun setAmount(entry: ItemDefinition, amount: Int) {
            val old = quantity(original, entry.key)
            val values = objectField(entry.key.field)
            if (old != amount || entry.key.id !in values) {
                values[entry.key.id] = JsonPrimitive(amount)
                result[entry.key.field] = JsonObject(values)
                changes += "${entry.label} [${entry.key.id}]: $old → $amount"
            }
        }
        chosen(ItemKind.TAPE, selection.tapes).forEach { entry ->
            // Historical edited saves may contain larger counts; the selected action normalizes to one.
            setAmount(entry, 1)
        }
        selection.increments.forEach { (key, delta) ->
            val entry = ItemCatalog.byKey[key]
            require(entry?.kind == ItemKind.QUANTITY && delta > 0) { "Incremental changes are not supported for this item" }
            val next = quantity(original, key).toLong() + delta
            require(next <= Int.MAX_VALUE) { "${entry!!.label} increment would exceed the integer range; reduce the count" }
            setAmount(entry!!, next.toInt())
        }
        selection.amounts.forEach { (key, amount) ->
            val entry = ItemCatalog.byKey[key]
            require(entry?.kind in setOf(ItemKind.AMOUNT, ItemKind.QUANTITY) && amount >= 0) { "Direct quantity changes are not supported for this item" }
            setAmount(entry!!, amount)
        }
        if (chosen(ItemKind.BLUEPRINT, selection.blueprints).isNotEmpty()) {
            val values = objectField("blueprints")
            chosen(ItemKind.BLUEPRINT, selection.blueprints).forEach { entry ->
                val old = values[entry.key.id]
                require(old == null || old is JsonPrimitive && old.isString && old.content in setOf("Got", "Researched")) {
                    "${entry.key.id}: blueprint status is unknown; no changes will be made"
                }
                if (old?.jsonPrimitive?.content != "Researched") {
                    values[entry.key.id] = JsonPrimitive("Researched")
                    changes += "${entry.label} [${entry.key.id}]: researched"
                }
            }
            result["blueprints"] = JsonObject(values)
        }
        if (chosen(ItemKind.FACILITY, selection.facilities).isNotEmpty()) {
            val old = result["itemUnlock"] ?: JsonArray(emptyList())
            require(old is JsonArray && old.all { it is JsonPrimitive && it.isString }) { "Facility list format is unknown" }
            val entries = old.toMutableList()
            chosen(ItemKind.FACILITY, selection.facilities).forEach { entry ->
                val value = JsonPrimitive(entry.key.id)
                if (value !in entries) {
                    entries += value
                    changes += "${entry.label} [${entry.key.id}]: added to facility list"
                }
            }
            result["itemUnlock"] = JsonArray(entries)
        }
        if (chosen(ItemKind.JEWELRY, selection.jewelry).isNotEmpty()) {
            val values = objectField("jewelryData")
            chosen(ItemKind.JEWELRY, selection.jewelry).forEach { entry ->
                val old = values[entry.key.id]
                require(old == null || old is JsonObject) { "${entry.key.id}: jewelry structure is unknown" }
                val fields = (old as? JsonObject)?.toMutableMap() ?: linkedMapOf()
                val item = fields["item"]
                require(item == null || item == JsonPrimitive(entry.key.id)) { "Jewelry ID mismatch" }
                fields["item"] = JsonPrimitive(entry.key.id)
                fields["durability"] = JsonPrimitive(100)
                for (rune in listOf("rune1", "rune2")) {
                    val value = fields[rune]
                    require(value == null || value is JsonPrimitive && value.isString) { "Jewelry rune format is unknown" }
                    if (value == null) fields[rune] = JsonPrimitive("None")
                }
                val updated = JsonObject(fields)
                if (updated != old) {
                    values[entry.key.id] = updated
                    changes += "${entry.label} [${entry.key.id}]: jewelry charged to 100"
                }
            }
            result["jewelryData"] = JsonObject(values)
            for (field in listOf("jewelryPlayerData", "jewelryBlueprints")) {
                // Preserve all existing equipped relationships and blueprint records, including unknown formats.
                if (field !in result) {
                    result[field] = JsonArray(emptyList())
                    changes += "$field: missing, initialized to an empty list"
                }
            }
        }
        val root = JsonObject(result)
        return ItemPatch(if (root == original) bytes else ItemCodec.encode(root, bytes), root, changes)
    }
}
