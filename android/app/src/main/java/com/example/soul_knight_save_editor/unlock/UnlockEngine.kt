package com.example.soul_knight_save_editor.unlock

import kotlinx.serialization.json.*
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import javax.xml.parsers.DocumentBuilderFactory
import org.xml.sax.InputSource
import java.io.StringReader

data class SkinId(val hero: Int, val skin: Int)
data class SkillId(val hero: Int, val skill: Int)
data class HeroProgress(val hero: Int, val level: Int?, val levelError: String?, val skills: Map<Int, Boolean>, val skillError: String?)
data class Hero(val index: Int, val name: String, val unlocked: Boolean?, val skins: Map<Int, Int>)
data class Catalog(val accounts: List<String>, val account: String, val heroes: List<Hero>, val xmlOnly: Boolean)
data class UnlockSelection(val heroes: Set<Int> = emptySet(), val skins: Set<SkinId> = emptySet(),
    val levels: Boolean = false, val skills: Boolean = false, val pets: Boolean = false,
    val levelHeroes: Set<Int> = emptySet(), val skillIds: Set<SkillId> = emptySet(), val petIds: Set<String> = emptySet(),
    val relock: Boolean = false) {
    val hasProgress get() = levels || skills || levelHeroes.isNotEmpty() || skillIds.isNotEmpty()
}
data class UnlockPatch(val game: ByteArray?, val prefs: ByteArray, val changes: List<String>)

/** Edits only existing, verified local character keys. No generic field editor is exposed. */
object UnlockEngine {
    private val json = Json { isLenient = false }
    private val key = byteArrayOf(115,108,99,122,125,103,117,99,127,87,109,108,107,74,95)
    private val roleKey = SaveAccountId.roleUnlock
    private val skinKey = SaveAccountId.skinUnlock
    const val MAX_BYTES = 4 * 1024 * 1024

    fun sha(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    fun xor(bytes: ByteArray): ByteArray = ByteArray(bytes.size) { (bytes[it].toInt() xor key[it % key.size].toInt()).toByte() }
    fun utf8(bytes: ByteArray): String {
        require(bytes.size <= MAX_BYTES) { "The file exceeds the currently supported size; no changes were made" }
        return Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
    }

    fun game(bytes: ByteArray): JsonObject {
        val root = json.parseToJsonElement(utf8(xor(bytes))).jsonObject
        val heroes = root["heroUnlock"] as? JsonObject ?: error("game.data has no recognizable hero structure; nothing will be written")
        val skins = root["skinLock"] as? JsonObject ?: error("game.data has no recognizable skin structure; nothing will be written")
        require(heroes.isNotEmpty() && heroes.values.all { it is JsonPrimitive && !it.isString && it.booleanOrNull != null }) { "The hero format has changed; nothing will be written" }
        skins.forEach { (name, entries) ->
            require(name in heroes && entries is JsonArray) { "The skin mapping is incomplete; nothing will be written" }
            val ids = entries.jsonArray.map { entry ->
                val obj = entry.jsonObject
                val id = (obj["Key"] as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull
                val state = (obj["Value"] as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull
                require(id != null && id >= 0 && state != null) { "The skin format has changed; nothing will be written" }
                id
            }
            require(ids.distinct().size == ids.size) { "Duplicate skin ID; nothing will be written" }
        }
        return root
    }

    fun prefs(bytes: ByteArray): Map<String, Element> {
        val text = utf8(bytes)
        require(!text.contains("<!DOCTYPE", true) && !text.contains("<!ENTITY", true)) { "XML contains an unsupported external declaration" }
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            runCatching { isXIncludeAware = false }
            isExpandEntityReferences = false
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        }
        val builder = factory.newDocumentBuilder().apply {
            setEntityResolver { _, _ -> InputSource(StringReader("")) }
        }
        val document = builder.parse(ByteArrayInputStream(bytes))
        require(document.documentElement.tagName == "map") { "Not recognized as PlayerPrefs" }
        val result = linkedMapOf<String, Element>()
        val nodes = document.documentElement.childNodes
        for (i in 0 until nodes.length) {
            val node = nodes.item(i) as? Element ?: continue
            val name = node.getAttribute("name")
            require(name.isNotEmpty() && name !in result) { "XML has duplicate or unnamed entries; nothing will be written" }
            result[name] = node
        }
        return result
    }

    fun recognizesPrefs(bytes: ByteArray): Boolean = runCatching {
        prefs(bytes).keys.any { roleKey.matches(it) || skinKey.matches(it) }
    }.getOrDefault(false)

    private fun value(node: Element) = if (node.hasAttribute("value")) node.getAttribute("value") else node.textContent
    private fun bool(node: Element): Boolean = when (value(node).lowercase()) {
        "true", "1" -> true
        "false", "0" -> false
        else -> error("Hero status format is unknown; nothing will be written")
    }
    private fun prefKey(account: String, suffix: String) = if (account.isEmpty()) suffix else "${account}_$suffix"

    fun catalog(gameBytes: ByteArray?, prefsBytes: ByteArray, selectedAccount: String? = null): Catalog {
        val nodes = prefs(prefsBytes)
        val matches = nodes.keys.mapNotNull { roleKey.matchEntire(it) ?: skinKey.matchEntire(it) }
        val accounts = matches.map { it.groupValues[1] }.distinct().sorted()
        require(accounts.isNotEmpty()) { "Hero or skin signature keys were not found. Confirm the channel package name and that the save has been created" }
        val account = selectedAccount ?: accounts.singleOrNull() ?: error("Multiple accounts detected. Select an account in Expert Mode")
        require(account in accounts) { "The selected account is no longer in the current file. Scan again" }
        // game.data has no proven account identity: never guess when old UID keys coexist.
        require(gameBytes == null || accounts.size == 1) { "The mapping between multiple account keys and game.data is unclear; staying read-only" }
        val root = gameBytes?.let(::game)
        val names = root?.get("heroUnlock")?.jsonObject?.keys?.toList()
        val indexes = matches.filter { it.groupValues[1] == account }.map { it.groupValues[2].toInt() }.distinct().sorted()
        val heroes = indexes.map { index ->
            val unlockNode = nodes[prefKey(account, "c${index}_unlock")]
            if (unlockNode != null) require(unlockNode.tagName in setOf("int", "string", "boolean")) { "Unsupported hero key type" }
            val skins = linkedMapOf<Int, Int>()
            nodes.forEach { (name, node) ->
                val match = skinKey.matchEntire(name)
                if (match != null && match.groupValues[1] == account && match.groupValues[2].toInt() == index) {
                    require(node.tagName == "int") { "Unsupported skin key type" }
                    skins[match.groupValues[3].toInt()] = value(node).toIntOrNull() ?: error("The skin value is not an integer")
                }
            }
            if (names != null) require(index in names.indices) { "The hero ID in XML and game.data does not match; nothing will be written" }
            Hero(index, names?.get(index) ?: "Hero #$index", unlockNode?.let(::bool), skins)
        }
        return Catalog(accounts, account, heroes, gameBytes == null)
    }

    fun accounts(prefsBytes: ByteArray): List<String> = prefs(prefsBytes).keys
        .mapNotNull { roleKey.matchEntire(it) ?: skinKey.matchEntire(it) }.map { it.groupValues[1] }.distinct().sorted()

    /** Preserve XML byte layout except for existing, validated scalar tokens. */
    internal fun replaceXml(text: String, node: Element, replacement: String): String {
        val tag = node.tagName
        val name = Regex.escape(node.getAttribute("name"))
        val pattern = Regex("(?s)<$tag\\b[^>]*\\bname\\s*=\\s*[\"']$name[\"'][^>]*(?:/>|>.*?</$tag\\s*>)")
        val found = pattern.findAll(text).toList()
        require(found.size == 1) { "The XML target is not unique; no changes were made" }
        val match = found.single()
        val token = match.value
        val updated = if (node.hasAttribute("value")) {
            val attr = Regex("\\bvalue\\s*=\\s*([\"'])(.*?)\\1").find(token) ?: error("Failed to locate the XML attribute")
            val range = attr.groups[2]!!.range
            token.replaceRange(range, replacement)
        } else {
            require(tag == "string") { "Unsupported XML text state" }
            token.substringBefore('>') + ">" + replacement + "</$tag>"
        }
        return text.replaceRange(match.range, updated)
    }

    /** Per-role availability; malformed progression does not disable independent role/skin edits. */
    fun progression(gameBytes: ByteArray?, prefsBytes: ByteArray, account: String): List<HeroProgress> {
        val catalog = catalog(gameBytes, prefsBytes, account)
        val nodes = prefs(prefsBytes)
        val root = gameBytes?.let(::game)
        return catalog.heroes.map { hero ->
            val level = runCatching {
                val number = (root?.get("heroLevel") as? JsonObject)?.get(hero.name) as? JsonPrimitive
                val old = number?.takeUnless { it.isString }?.intOrNull
                val node = nodes[prefKey(account, "c${hero.index}_level")]
                require(old != null && old >= 0 && node?.tagName == "int" && value(node).toIntOrNull() == old) { "Level is missing, in an unknown format, or its mirror is inconsistent" }
                old
            }
            val skills = runCatching {
                val entries = (root?.get("heroSkillUnlock") as? JsonObject)?.get(hero.name) as? JsonArray ?: error("Skill structure is missing")
                val values = linkedMapOf<Int, Boolean>()
                entries.forEach { entry ->
                    val skill = entry as? JsonObject ?: error("Skill format is unknown")
                    val id = (skill["Key"] as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull
                    val unlocked = (skill["Value"] as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull
                    require(id != null && id >= 0 && id !in values && unlocked != null) { "Invalid skill ID or status" }
                    val node = nodes[prefKey(account, "c_${hero.name}_skill_${id}_unlock")]
                    require(node?.tagName == "int" && value(node) == if (unlocked) "1" else "0") { "Skill #$id mirror is missing or inconsistent" }
                    values[id] = unlocked
                }
                values.toMap()
            }
            HeroProgress(hero.index, level.getOrNull(), level.exceptionOrNull()?.message, skills.getOrNull().orEmpty(), skills.exceptionOrNull()?.message)
        }
    }

    fun unlock(gameBytes: ByteArray?, prefsBytes: ByteArray, account: String, selection: UnlockSelection,
        preserveReadingFlags: Boolean = false): UnlockPatch {
        require(!selection.relock) { "To re-lock, use RelockEngine with original-value verification" }
        val catalog = catalog(gameBytes, prefsBytes, account)
        require(selection.heroes.isNotEmpty() || selection.skins.isNotEmpty() || selection.hasProgress) { "Select what you want to change first" }
        require(gameBytes != null || !selection.hasProgress) { "Levels and skills require both game.data and XML for verification; only a single XML file is available now" }
        val nodes = prefs(prefsBytes)
        val byIndex = catalog.heroes.associateBy { it.index }
        var text = utf8(prefsBytes)
        val root = gameBytes?.let(::game)
        val gameHeroes = root?.get("heroUnlock")?.jsonObject?.toMutableMap()
        val gameSkins = root?.get("skinLock")?.jsonObject?.toMutableMap()
        val levelTargets = if (selection.levels) byIndex.keys else selection.levelHeroes
        val skillTargets = if (selection.skills) byIndex.keys else selection.skillIds.map { it.hero }.toSet()
        require((levelTargets + skillTargets).all { it in byIndex }) { "Cannot create levels or skills for an unknown hero" }
        val gameLevels = if (levelTargets.isNotEmpty()) (root?.get("heroLevel") as? JsonObject)?.toMutableMap()
            ?: error("game.data is missing the hero level structure; nothing will be written") else null
        val gameSkills = if (skillTargets.isNotEmpty()) (root?.get("heroSkillUnlock") as? JsonObject)?.toMutableMap()
            ?: error("game.data is missing the skill structure; nothing will be written") else null
        if (selection.levels || selection.skills) require(catalog.heroes.map { it.name }.toSet() == gameHeroes!!.keys) {
            "The XML hero catalog does not fully match game.data; nothing will be written"
        }
        val changes = mutableListOf<String>()
        selection.heroes.sorted().forEach { index ->
            val hero = byIndex[index] ?: error("The hero does not exist; cannot create an unknown entry")
            require(hero.unlocked != null) { "This hero has no recognizable unlock key" }
            val node = nodes.getValue(prefKey(account, "c${index}_unlock"))
            if (gameHeroes != null) require(gameHeroes[hero.name]?.jsonPrimitive?.booleanOrNull == hero.unlocked) { "Hero mirror is inconsistent. Reconfirm the local baseline" }
            if (!hero.unlocked) {
                text = replaceXml(text, node, if (node.tagName == "int") "1" else "true")
                gameHeroes?.set(hero.name, JsonPrimitive(true))
                changes += "Hero ${hero.name}: unlock"
            }
        }
        selection.skins.sortedWith(compareBy({ it.hero }, { it.skin })).forEach { id ->
            val hero = byIndex[id.hero] ?: error("Hero does not exist")
            val old = hero.skins[id.skin] ?: error("The skin does not exist; cannot create an unknown entry")
            var entries: JsonArray? = null
            if (gameSkins != null) {
                entries = gameSkins[hero.name] as? JsonArray ?: error("Skin mirror is missing")
                val entry = entries.singleOrNull { it.jsonObject["Key"]?.jsonPrimitive?.intOrNull == id.skin } ?: error("Skin mirror IDs are inconsistent")
                require(entry.jsonObject["Value"]?.jsonPrimitive?.intOrNull == old) { "Skin mirror is inconsistent. Reconfirm the local baseline" }
            }
            if (old != 1) {
                text = replaceXml(text, nodes.getValue(prefKey(account, "c${id.hero}_skin${id.skin}")), "1")
                if (entries != null) gameSkins!![hero.name] = JsonArray(entries.map {
                    if (it.jsonObject["Key"]!!.jsonPrimitive.int == id.skin) JsonObject(it.jsonObject + ("Value" to JsonPrimitive(1))) else it
                })
                changes += "${hero.name} / Skin #${id.skin}: $old → 1"
            }
        }
        if (levelTargets.isNotEmpty()) {
            if (selection.levels) require(gameLevels!!.keys == gameHeroes!!.keys) { "The hero level set does not match the hero unlock set; nothing will be written" }
            catalog.heroes.filter { it.index in levelTargets }.forEach { hero ->
                val old = (gameLevels!![hero.name] as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull ?: error("${hero.name} hero level is missing or in an unknown format; nothing will be written")
                val node = nodes[prefKey(account, "c${hero.index}_level")] ?: error("XML is missing the level mirror for ${hero.name}; nothing will be written")
                require(node.tagName == "int" && value(node).toIntOrNull() == old && old >= 0) { "${hero.name} level mirror is inconsistent; nothing will be written" }
                if (old < 7) {
                    text = replaceXml(text, node, "7")
                    gameLevels[hero.name] = JsonPrimitive(7)
                    changes += "${hero.name}: level $old → 7"
                }
            }
        }
        if (skillTargets.isNotEmpty()) {
            if (selection.skills) require(gameSkills!!.keys == gameHeroes!!.keys) { "The skill set does not match the hero's unlocked set; nothing will be written" }
            catalog.heroes.filter { it.index in skillTargets }.forEach { hero ->
                val entries = gameSkills!![hero.name] as? JsonArray ?: error("${hero.name} skills are missing or in an unknown format; nothing will be written")
                val ids = mutableSetOf<Int>()
                val patched = entries.map { entry ->
                    val skill = entry as? JsonObject ?: error("Skill entry format is unknown; nothing will be written")
                    val id = (skill["Key"] as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull ?: error("Skill ID format is unknown; nothing will be written")
                    require(id >= 0 && ids.add(id)) { "Duplicate or invalid skill ID; nothing will be written" }
                    if (!selection.skills && SkillId(hero.index, id) !in selection.skillIds) return@map entry
                    val unlocked = (skill["Value"] as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull ?: error("Skill status format is unknown; nothing will be written")
                    val node = nodes[prefKey(account, "c_${hero.name}_skill_${id}_unlock")]
                        ?: error("XML is missing the mirror for ${hero.name} skill #$id; nothing will be written")
                    require(node.tagName == "int" && value(node) == (if (unlocked) "1" else "0")) { "${hero.name} skill #$id mirror is inconsistent; nothing will be written" }
                    if (unlocked) entry else {
                        text = replaceXml(text, node, "1")
                        changes += "${hero.name} / Skill #$id: unlock"
                        JsonObject(skill + ("Value" to JsonPrimitive(true)))
                    }
                }
                require(selection.skills || selection.skillIds.filter { it.hero == hero.index }.all { it.skill in ids }) { "Cannot create a skill that does not exist" }
                gameSkills[hero.name] = JsonArray(patched)
            }
        }
        val changedPrefs = text.toByteArray(Charsets.UTF_8)
        val (encodedPrefs, flags) = if (preserveReadingFlags) changedPrefs to emptyList() else localReadingFlags(changedPrefs, account)
        changes += flags
        prefs(encodedPrefs)
        val encodedGame = root?.let {
            val fields = mutableMapOf<String, JsonElement>("heroUnlock" to JsonObject(gameHeroes!!), "skinLock" to JsonObject(gameSkins!!))
            if (gameLevels != null) fields["heroLevel"] = JsonObject(gameLevels)
            if (gameSkills != null) fields["heroSkillUnlock"] = JsonObject(gameSkills)
            val patched = JsonObject(it + fields)
            if (patched == it) gameBytes else xor(patched.toString().toByteArray(Charsets.UTF_8)).also { bytes -> require(game(bytes) == patched) }
        }
        val verified = catalog(encodedGame, encodedPrefs, account)
        selection.heroes.forEach { index -> require(verified.heroes.single { it.index == index }.unlocked == true) }
        selection.skins.forEach { id -> require(verified.heroes.single { it.index == id.hero }.skins[id.skin] == 1) }
        if (selection.hasProgress) {
            val checkedNodes = prefs(encodedPrefs)
            val checkedRoot = game(encodedGame!!)
            catalog.heroes.forEach { hero ->
                if (hero.index in levelTargets) {
                    val level = checkedRoot["heroLevel"]!!.jsonObject.getValue(hero.name).jsonPrimitive.int
                    require(level >= 7 && checkedNodes.getValue(prefKey(account, "c${hero.index}_level")).getAttribute("value").toInt() == level)
                }
                if (hero.index in skillTargets) checkedRoot["heroSkillUnlock"]!!.jsonObject.getValue(hero.name).jsonArray.forEach { entry ->
                    val id = entry.jsonObject.getValue("Key").jsonPrimitive.int
                    if (!selection.skills && SkillId(hero.index, id) !in selection.skillIds) return@forEach
                    require(entry.jsonObject.getValue("Value").jsonPrimitive.boolean &&
                        checkedNodes.getValue(prefKey(account, "c_${hero.name}_skill_${id}_unlock")).getAttribute("value") == "1")
                }
            }
        }
        return UnlockPatch(encodedGame, encodedPrefs, changes)
    }

    fun localReadingFlags(bytes: ByteArray, account: String): Pair<ByteArray, List<String>> {
        val nodes = prefs(bytes)
        val binding = ReadingFlagScope.bind(nodes, account)
        val scope = binding.scope ?: return bytes to
            listOfNotNull(binding.note.takeIf { ReadingFlagScope.rawScopes(nodes).isNotEmpty() })
        return localReadingFlagScopes(bytes, setOf(scope))
    }

    /** Explicit original scopes are used only when restoring the complete backed-up XML. */
    internal fun localReadingFlagScopes(bytes: ByteArray, scopes: Set<String>): Pair<ByteArray, List<String>> {
        val nodes = prefs(bytes)
        require(scopes.all { it.isEmpty() || Regex("^${SaveAccountId.TOKEN_PATTERN}$").matches(it) }) { "The reading flag scope format is unknown" }
        var text = utf8(bytes)
        val changes = mutableListOf<String>()
        for (scope in scopes) {
            for (flag in listOf("OpenRijTest", "OpenNewtonJsonTest")) {
                val name = if (scope.isEmpty()) flag else "${flag}_$scope"
                val node = nodes[name] ?: continue
                require(node.tagName == "int" && value(node) in setOf("0", "1")) { "Reading flag format is unknown; nothing will be written" }
                if (value(node) == "1") {
                    text = replaceXml(text, node, "0")
                    changes += "$flag: switched to local read (0)"
                }
            }
        }
        return text.toByteArray(Charsets.UTF_8) to changes
    }
}
