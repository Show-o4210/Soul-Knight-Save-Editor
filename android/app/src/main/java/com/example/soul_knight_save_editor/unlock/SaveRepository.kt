package com.example.soul_knight_save_editor.unlock

import kotlinx.serialization.json.*
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

data class SaveFile(val path: String, val bytes: ByteArray, val owner: String, val mode: String, val context: String)
data class SaveSnapshot(val packageName: String, val user: Int, val prefs: SaveFile?, val game: SaveFile?, val items: List<SaveFile> = emptyList(),
    val statistics: List<SaveFile> = emptyList(), val weaponSkins: List<SaveFile> = emptyList()) {
    val files get() = listOfNotNull(prefs, game) + items + statistics + weaponSkins
}
data class SavePlan(val outputs: Map<String, ByteArray>, val changes: List<String>, val sections: Map<String, List<String>> = emptyMap())
interface DeviceStorage {
    val backendId: String get() = "native-root"
    fun assertIdleForRecovery() {}
    /** Legacy API name: reject a running game; no process is killed. */
    fun stop(packageName: String, user: Int)
    fun read(path: String): SaveFile
    fun replace(file: SaveFile, bytes: ByteArray)
}

/** One serialized writer. A durable journal survives process death between file replacements. */
class SaveRepository(private val directory: File, private val device: DeviceStorage) {
    init { require(directory.exists() || directory.mkdirs()) }
    private fun persist(file: File, text: String) {
        val temp = File(file.parentFile, "${file.name}.pending")
        FileOutputStream(temp).use { it.write(text.toByteArray()); it.fd.sync() }
        check(temp.renameTo(file)) { "Unable to save the transaction state; writing stopped" }
    }
    private fun writeBytes(file: File, bytes: ByteArray) {
        FileOutputStream(file).use { it.write(bytes); it.fd.sync() }
        require(file.readBytes().contentEquals(bytes)) { "Backup verification failed" }
    }
    private fun status(folder: File, state: String) {
        // Append-only states avoid platform-dependent replacement of an existing journal.
        // An interrupted partial line is ignored by stateOf; the previous durable state wins.
        FileOutputStream(File(folder, "state"), true).use { it.write(("\n" + state + "\n").toByteArray()); it.fd.sync() }
    }
    private fun stateOf(folder: File): String {
        val file = File(folder, "state")
        if (!file.exists()) return ""
        return file.readText().substringBeforeLast('\n', "").lineSequence().lastOrNull().orEmpty()
    }
    private fun records(): List<File> = directory.listFiles().orEmpty().filter { it.isDirectory && File(it, "manifest.json").exists() }.sortedByDescending { it.name }
    fun pending(): List<String> = records().filter { stateOf(it) !in setOf("complete", "rolled_back", "restored") }.map { it.name }
    fun packageName(id: String): String = manifest(folder(id)).getValue("package").jsonPrimitive.content
    fun backendId(id: String): String {
        val record = folder(id)
        val state = File(record, "state")
        val selected = if (state.exists()) state.readText().substringBeforeLast('\n', "").lineSequence()
            .lastOrNull { it.startsWith("backend:") }?.removePrefix("backend:") else null
        return selected ?: manifest(record)["backend"]?.jsonPrimitive?.content ?: "native-root"
    }
    fun completed(packageName: String? = null): List<String> = records().filter {
        stateOf(it) == "complete" && (packageName == null || manifest(it)["package"]?.jsonPrimitive?.content == packageName)
    }.map { it.name }
    fun exportable(packageName: String? = null): List<String> = records().filter {
        packageName == null || manifest(it)["package"]?.jsonPrimitive?.content == packageName
    }.map { it.name }
    fun history(): List<BackupRecord> = records().filter { stateOf(it) in setOf("complete", "rolled_back", "restored") }.map {
        val data = manifest(it)
        BackupRecord("transaction:${it.name}", data.getValue("package").jsonPrimitive.content,
            it.name.substringBefore('-').toLong(), data.getValue("entries").jsonArray.size, "pre-change")
    }
    internal fun relockHistory(packageName: String): Pair<List<BackupRecord>, Int> {
        val valid = mutableListOf<BackupRecord>()
        var invalid = 0
        records().forEach { record ->
            try {
                if (stateOf(record) !in setOf("complete", "rolled_back", "restored")) return@forEach
                val data = manifest(record)
                if (data.getValue("package").jsonPrimitive.content != packageName) return@forEach
                valid += BackupRecord("transaction:${record.name}", packageName,
                    record.name.substringBefore('-').toLong(), data.getValue("entries").jsonArray.size, "pre-change")
            } catch (_: Exception) { invalid++ }
        }
        return valid to invalid
    }
    @Synchronized fun delete(id: String) {
        val record = folder(id)
        require(stateOf(record) in setOf("complete", "rolled_back", "restored")) { "Cannot clean up an unfinished transaction" }
        require(record.canonicalFile.parentFile == directory.canonicalFile)
        check(record.deleteRecursively()) { "Could not delete the old backup" }
    }
    @Synchronized fun originals(id: String): BackupPayload {
        val folder = folder(id)
        val metadata = manifest(folder)
        val files = metadata.getValue("entries").jsonArray.mapIndexed { index, entry -> entryFile(folder, index, entry.jsonObject, "before") }
        return BackupPayload(metadata.getValue("package").jsonPrimitive.content, metadata.getValue("user").jsonPrimitive.int, files, "pre-change")
    }
    /** Read only the hashed PlayerPrefs original, without loading unrelated large shard backups. */
    @Synchronized fun relockPrefs(id: String, snapshot: SaveSnapshot): BackupPayload? {
        val target = snapshot.prefs ?: return null
        val record = folder(id)
        require(stateOf(record) in setOf("complete", "rolled_back", "restored")) { "An unfinished transaction cannot supply original values for re-locking" }
        val metadata = manifest(record)
        if (metadata.getValue("package").jsonPrimitive.content != snapshot.packageName ||
            metadata.getValue("user").jsonPrimitive.int != snapshot.user) return null
        fun alias(path: String) = if (snapshot.user == 0) path.replaceFirst("/data/user/0/", "/data/data/") else path
        val matches = metadata.getValue("entries").jsonArray.withIndex().filter {
            alias(it.value.jsonObject.getValue("path").jsonPrimitive.content) == alias(target.path)
        }
        require(matches.size <= 1) { "The backup contains more than one matching hero XML" }
        val found = matches.singleOrNull() ?: return null
        val file = entryFile(record, found.index, found.value.jsonObject, "before")
        return BackupPayload(snapshot.packageName, snapshot.user, listOf(file), "pre-change").also(BackupArchive::validate)
    }
    private fun folder(id: String): File {
        require(Regex("^[0-9]+-[a-f0-9-]+$").matches(id))
        return File(directory, id).also { require(it.isDirectory) }
    }
    private fun manifest(folder: File) = Json.parseToJsonElement(File(folder, "manifest.json").readText()).jsonObject
    private fun same(a: SaveFile, b: SaveFile) = a.bytes.contentEquals(b.bytes) && a.owner == b.owner && a.mode == b.mode && a.context == b.context

    @Synchronized fun apply(snapshot: SaveSnapshot, patch: UnlockPatch): String {
        val proposed = mutableMapOf(requireNotNull(snapshot.prefs).path to patch.prefs)
        snapshot.game?.let { proposed[it.path] = requireNotNull(patch.game) }
        return apply(snapshot, SavePlan(proposed, patch.changes))
    }

    @Synchronized fun apply(snapshot: SaveSnapshot, plan: SavePlan): String {
        require(pending().isEmpty()) { "An unfinished write-back exists. Restore it first" }
        require(snapshot.files.map { it.path }.distinct().size == snapshot.files.size) { "Duplicate save path" }
        val originals = snapshot.files.associate { it.path to it.bytes }
        require(plan.outputs.isNotEmpty() && plan.outputs.keys.all { it in originals }) { "The change target is not in the scan results" }
        require(plan.outputs.values.all { it.size in 1..UnlockEngine.MAX_BYTES }) { "The modified result exceeds the file size limit" }
        return commit(snapshot, originals + plan.outputs)
    }

    private fun commit(snapshot: SaveSnapshot, proposed: Map<String, ByteArray>, restoring: Boolean = false): String {
        device.stop(snapshot.packageName, snapshot.user)
        // Recheck every captured file, including unchanged mirrors, while the game is closed.
        snapshot.files.forEach { if (!same(it, device.read(it.path))) throw SaveSnapshotChanged("The save changed after scanning. Load it again; the new progress will not be overwritten") }
        device.stop(snapshot.packageName, snapshot.user)
        val changed = snapshot.files.filter { !it.bytes.contentEquals(proposed.getValue(it.path)) }
        require(changed.isNotEmpty()) { "The selected content has no changes to write back" }
        val id = "${System.currentTimeMillis()}-${UUID.randomUUID()}"
        val folder = File(directory, id).apply { check(mkdir()) }
        // Preserve reading preferences even when this edit did not change them. A future restore
        // must be able to reset the flags after the game has enabled them again.
        val captured = if (restoring) snapshot.files else
            (changed + snapshot.files.filter { it.path.contains("/shared_prefs/") }).distinctBy { it.path }
        val entries = captured.mapIndexed { index, original ->
            val after = proposed.getValue(original.path)
            writeBytes(File(folder, "$index.before"), original.bytes)
            writeBytes(File(folder, "$index.after"), after)
            buildJsonObject {
                put("path", original.path); put("owner", original.owner); put("mode", original.mode); put("context", original.context)
                put("before", UnlockEngine.sha(original.bytes)); put("after", UnlockEngine.sha(after))
            }
        }
        persist(File(folder, "manifest.json"), buildJsonObject {
            put("schema", 1); put("package", snapshot.packageName); put("user", snapshot.user)
            put("backend", device.backendId)
            snapshot.prefs?.let { put("prefsPath", it.path) }; snapshot.game?.let { put("gamePath", it.path) }
            put("entries", JsonArray(entries))
        }.toString())
        status(folder, "prepared")
        try {
            status(folder, "applying")
            changed.forEach { original ->
                device.stop(snapshot.packageName, snapshot.user)
                if (!same(original, device.read(original.path))) throw SaveSnapshotChanged("A file change was detected before write-back; operation stopped")
                device.stop(snapshot.packageName, snapshot.user)
                device.replace(original, proposed.getValue(original.path))
                device.stop(snapshot.packageName, snapshot.user)
                val actual = device.read(original.path)
                require(same(original.copy(bytes = proposed.getValue(original.path)), actual)) { "Write-back or permission re-read mismatch" }
            }
            device.stop(snapshot.packageName, snapshot.user)
            status(folder, "complete")
            return id
        } catch (error: Exception) {
            if (generateSequence<Throwable>(error) { it.cause }.any { it is AccessFailure && it.uncertainWrite }) {
                status(folder, "recovery_required")
                throw IllegalStateException("The write-back result is not yet known; the backup and transaction have been kept. After the channel confirms the write task has ended, recover the unfinished transaction manually ($id)", error)
            }
            val recovery = runCatching { recover(id) }
            if (recovery.isFailure) {
                status(folder, "recovery_required")
                throw IllegalStateException("Write-back was interrupted; the backup has been kept. Recover the unfinished transaction first ($id)", error)
            }
            throw IllegalStateException("Write-back did not complete; the original file was restored. ${error.message}", error)
        }
    }

    private fun entryFile(folder: File, index: Int, entry: JsonObject, side: String): SaveFile {
        val bytes = File(folder, "$index.$side").readBytes()
        require(UnlockEngine.sha(bytes) == entry.getValue(side).jsonPrimitive.content) { "Backup hash mismatch; restore refused" }
        return SaveFile(entry.getValue("path").jsonPrimitive.content, bytes, entry.getValue("owner").jsonPrimitive.content,
            entry.getValue("mode").jsonPrimitive.content, entry.getValue("context").jsonPrimitive.content)
    }

    @Synchronized fun recover(id: String) {
        val folder = folder(id)
        val manifest = manifest(folder)
        if (stateOf(folder) !in setOf("complete", "rolled_back", "restored")) {
            require(backendId(id) == device.backendId) { "An unfinished transaction must be recovered using the original save access method" }
        }
        device.assertIdleForRecovery()
        device.stop(manifest.getValue("package").jsonPrimitive.content, manifest.getValue("user").jsonPrimitive.int)
        val entries = manifest.getValue("entries").jsonArray
        // Unknown third-party changes are never overwritten by automatic crash recovery.
        entries.forEachIndexed { index, json ->
            device.stop(manifest.getValue("package").jsonPrimitive.content, manifest.getValue("user").jsonPrimitive.int)
            val entry = json.jsonObject
            val before = entryFile(folder, index, entry, "before")
            val after = entryFile(folder, index, entry, "after")
            val live = device.read(before.path)
            require(same(live, before) || same(live, after)) { "A new change outside the transaction was detected; automatic recovery is paused. Keep the backup" }
        }
        // A manual restore may use the selected backend. Persist it before any replacement so
        // an interrupted restore is pending and cannot continue through a different backend.
        if (backendId(id) != device.backendId) {
            // The existing append-only journal also works on hosts where renameTo cannot
            // replace a manifest. A crash after this line already makes the record pending.
            status(folder, "backend:${device.backendId}")
        }
        status(folder, "recovering")
        entries.indices.reversed().forEach { index ->
            device.stop(manifest.getValue("package").jsonPrimitive.content, manifest.getValue("user").jsonPrimitive.int)
            val entry = entries[index].jsonObject
            val before = entryFile(folder, index, entry, "before")
            val after = entryFile(folder, index, entry, "after")
            val live = device.read(before.path)
            require(same(live, before) || same(live, after)) { "A new change outside the transaction was detected before recovery; stopped. Keep the backup" }
            if (!same(live, before)) {
                device.stop(manifest.getValue("package").jsonPrimitive.content, manifest.getValue("user").jsonPrimitive.int)
                device.replace(before, before.bytes)
            }
            device.stop(manifest.getValue("package").jsonPrimitive.content, manifest.getValue("user").jsonPrimitive.int)
            require(same(device.read(before.path), before)) { "Restore re-read failed" }
        }
        status(folder, "rolled_back")
    }

    /** User-selected restore is a NEW transaction; crash recovery still performs an exact rollback. */
    @Synchronized fun restore(id: String, dataMode: SaveDataMode = SaveDataMode.LEGACY) {
        require(pending().isEmpty()) { "Please restore the unfinished transaction first" }
        val record = folder(id)
        require(stateOf(record) in setOf("complete", "rolled_back", "restored")) { "Please restore the unfinished transaction first" }
        val payload = originals(id)
        val prefsPath = manifest(record)["prefsPath"]?.jsonPrimitive?.content
        restore(payload, prefsPath, dataMode)
    }

    @Synchronized fun restore(payload: BackupPayload, fallbackPrefsPath: String? = null,
        dataMode: SaveDataMode = SaveDataMode.LEGACY) {
        require(pending().isEmpty()) { "Please restore the unfinished transaction first" }
        BackupArchive.validate(payload)
        val fallback = fallbackPrefsPath?.takeIf { path -> payload.files.none { it.path.contains("/shared_prefs/") } }
        if (fallback != null) {
            require(fallback.contains("/shared_prefs/"))
            BackupArchive.validate(payload.copy(files = payload.files + SaveFile(fallback, byteArrayOf(1), "", "", "")))
        }
        device.assertIdleForRecovery()
        device.stop(payload.packageName, payload.user)
        val files = payload.files + listOfNotNull(fallback?.let(device::read))
        val shardAccounts = payload.files.mapNotNull { EditEngine.itemAccount(it.path) ?: EditEngine.statisticAccount(it.path) ?: EditEngine.weaponSkinAccount(it.path) }.distinct()
        val proposed = files.associate { source ->
            var bytes = source.bytes
            if (dataMode == SaveDataMode.LEGACY && source.path.contains("/shared_prefs/")) {
                val nodes = UnlockEngine.prefs(bytes)
                // The whole backed-up XML is restored. A fallback XML, however, is current data:
                // bind restored file accounts to their explicit Chilly UID before touching it.
                // Modern restores retain backup bytes (or untouched current fallback bytes).
                bytes = if (source.path == fallback) {
                    shardAccounts.fold(bytes) { currentXml, account -> UnlockEngine.localReadingFlags(currentXml, account).first }
                } else UnlockEngine.localReadingFlagScopes(bytes, ReadingFlagScope.rawScopes(nodes)).first
            }
            source.path to bytes
        }
        // Use live ownership/labels, rather than restoring stale application UIDs from the ZIP.
        val current = files.map { device.read(it.path) }
        if (current.all { it.bytes.contentEquals(proposed.getValue(it.path)) }) return
        commit(SaveSnapshot(payload.packageName, payload.user, null, null, current), proposed, restoring = true)
    }
}
