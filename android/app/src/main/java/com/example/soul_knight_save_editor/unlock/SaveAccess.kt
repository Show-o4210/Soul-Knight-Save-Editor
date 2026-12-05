package com.example.soul_knight_save_editor.unlock

import java.util.concurrent.TimeUnit

enum class AccessBackend(val id: String, val label: String) {
    NATIVE_ROOT("native-root", "Native Root"), SHIZUKU_ROOT("shizuku-root", "Shizuku Root");
    companion object { fun fromId(id: String) = entries.firstOrNull { it.id == id } ?: NATIVE_ROOT }
}

enum class AccessFailureKind {
    ROOT_IDENTITY, TARGET_ACCESS_DENIED, COMMAND_FAILED, SESSION_DISCONNECTED, TIMEOUT, IO, OUTPUT_LIMIT, WRITE_NOT_IDLE,
    GAME_RUNNING, PROCESS_CHECK_FAILED, SOURCE_CHANGED
}

/** Diagnostic data never contains commands, save paths, file bodies or account identifiers. */
data class AccessDiagnostic(val backend: AccessBackend, val stage: String, val packageName: String?, val user: Int?,
    val identity: String, val exitCode: Int?, val elapsedMillis: Long, val mergedOutput: String) {
    fun render(): String = "Backend: ${backend.label}\nStage: $stage\nTarget package: ${packageName ?: "unspecified"}\nAndroid user: ${user ?: "unspecified"}" +
        "\nActual identity: $identity\nExit code: ${exitCode ?: "not available"}\nElapsed: ${elapsedMillis} ms\nMerged output (redacted):\n${mergedOutput.take(1536)}"
}

class AccessFailure(val kind: AccessFailureKind, message: String, val diagnostic: AccessDiagnostic? = null,
    val uncertainWrite: Boolean = false, cause: Throwable? = null) : IllegalStateException(message, cause)

/** The selected instance owns scanning, backup reads and every transaction file operation. */
interface SaveAccess : DeviceStorage, AutoCloseable {
    val backend: AccessBackend
    override val backendId: String get() = backend.id
    val latestDiagnostic: AccessDiagnostic? get() = null
    fun ensureReady()
    fun scan(packageName: String, user: Int): SaveSnapshot
    fun refresh(target: PinnedSaveTarget): SaveSnapshot
    fun discover(user: Int, preferred: String, ownPackage: String, isCancelled: () -> Boolean,
        progress: (DiscoveryProgress) -> Unit, found: (GameCandidate) -> Unit): DiscoveryProgress
    fun backup(packageName: String, user: Int): BackupPayload
    fun verifySnapshot(snapshot: SaveSnapshot) = SaveReadConsistency.verify(snapshot.packageName, snapshot.user,
        snapshot.files, ::stop, ::read)
    fun freeSnapshot(packageName: String, user: Int): SaveSnapshot = backup(packageName, user).let {
        SaveSnapshot(it.packageName, it.user, null, null, it.files)
    }
    override fun assertIdleForRecovery() {}
}

/** Shared recognition policy; the privileged service exposes only these fixed primitives. */
abstract class BaseSaveAccess(final override val backend: AccessBackend) : SaveAccess, SaveScanAccess {
    protected var cancellation: (() -> Boolean)? = null
    private var readDeadline = 0L
    protected open fun readNowNanos(): Long = System.nanoTime()
    protected fun checkCancellation() {
        if (readDeadline != 0L && readNowNanos() >= readDeadline)
            throw AccessFailure(AccessFailureKind.TIMEOUT, "Read operation timed out. Keep the game closed and try again")
        if (cancellation?.invoke() == true) throw DiscoveryCancelled()
    }
    protected fun remainingReadMillis(maximumMillis: Long): Long {
        checkCancellation()
        return if (readDeadline == 0L) maximumMillis else
            minOf(maximumMillis, TimeUnit.NANOSECONDS.toMillis(readDeadline - readNowNanos()).coerceAtLeast(1))
    }
    private fun <T> reading(block: () -> T): T {
        val previous = readDeadline
        if (previous == 0L) readDeadline = readNowNanos() + TimeUnit.MINUTES.toNanos(2)
        return try { checkCancellation(); block().also { checkCancellation() } } finally { readDeadline = previous }
    }
    abstract fun packages(user: Int): String
    abstract fun probePaths(packageName: String, user: Int): List<String>
    abstract fun version(packageName: String): String
    abstract fun backupPaths(packageName: String, user: Int): List<String>
    abstract fun readBackup(path: String): SaveFile

    final override fun freeSnapshot(packageName: String, user: Int): SaveSnapshot = reading {
        val root = SaveLayout.root(packageName, user)
        stop(packageName, user)
        require(exists(root)) { "No data was found for the selected version. Switch game versions, or scan all game versions and load again." }
        val paths = backupPaths(packageName, user)
        require(paths.size <= 120) { "The number of .data files exceeds the supported range" }
        var total = 0L
        fun readBounded(path: String): SaveFile = readBackup(path).also {
            total += it.bytes.size
            require(total <= BackupArchive.MAX_TOTAL_BYTES) { "The total local file size exceeds 64 MiB" }
        }
        val data = paths.map(::readBounded)
        val prefsPaths = list(root, SaveSource.PREFS)
        require(prefsPaths.size <= 128) { "Too many config files" }
        val prefs = prefsPaths.map(::readBounded)
        require(data.isNotEmpty() || prefs.isNotEmpty()) { "No .data or XML files were found. Create a save in the game first" }
        require(data.size + prefs.size <= 128) { "The number of files exceeds the supported range" }
        val payload = BackupPayload(packageName, user, data + prefs)
        BackupArchive.validate(payload)
        SaveReadConsistency.verify(packageName, user, payload.files, ::stop, ::readBackup)
        SaveSnapshot(packageName, user, prefs.firstOrNull(), null, data + prefs.drop(1))
    }

    final override fun scan(packageName: String, user: Int) = reading { SaveScanner.scan(this, packageName, user) }
    final override fun refresh(target: PinnedSaveTarget) = reading { SaveScanner.refresh(this, target) }
    final override fun verifySnapshot(snapshot: SaveSnapshot) = reading {
        BackupArchive.validate(BackupPayload(snapshot.packageName, snapshot.user, snapshot.files))
        SaveReadConsistency.verify(snapshot.packageName, snapshot.user, snapshot.files, ::stop, ::readBackup)
    }
    final override fun discover(user: Int, preferred: String, ownPackage: String, isCancelled: () -> Boolean,
        progress: (DiscoveryProgress) -> Unit, found: (GameCandidate) -> Unit): DiscoveryProgress {
        require(user >= 0 && SaveLayout.packagePattern.matches(preferred) && SaveLayout.packagePattern.matches(ownPackage)) { "Invalid package name or Android user ID" }
        cancellation = isCancelled
        try {
            ensureReady()
            val candidates = SaveDiscovery.packages(packages(user), preferred, ownPackage)
            require(candidates.size <= SaveDiscovery.MAX_PACKAGES) { "More installed apps than the search limit. Enter the target package name manually" }
            var state = DiscoveryProgress(total = candidates.size)
            val deadline = System.nanoTime() + TimeUnit.MINUTES.toNanos(2)
            progress(state)
            for (pkg in candidates) {
                checkCancellation()
                if (System.nanoTime() >= deadline) return state
                try {
                    stop(pkg, user)
                    val paths = probePaths(pkg, user)
                    val evidence = linkedSetOf<String>()
                    var incomplete = paths.size > SaveDiscovery.MAX_PROBES
                    for (path in paths.take(SaveDiscovery.MAX_PROBES)) {
                        checkCancellation()
                        if (System.nanoTime() >= deadline) { incomplete = true; break }
                        try {
                            val name = path.substringAfterLast('/')
                            if (name.endsWith(".xml") && "XML hero/skin signature" in evidence || name.startsWith("item_data") && "Item shard structure" in evidence) continue
                            val bytes = read(path).bytes
                            when {
                                name.endsWith(".xml") && SaveDiscovery.xml(bytes) -> evidence += "XML hero/skin signature"
                                name == "game.data" && SaveDiscovery.game(bytes) -> evidence += "game hero/skin structure"
                                EditEngine.itemAccount(path) != null && SaveDiscovery.item(bytes) -> evidence += "Item shard structure"
                            }
                        } catch (error: DiscoveryCancelled) { throw error }
                        catch (error: Exception) { rethrowConnectionFailure(error); incomplete = true }
                    }
                    if (evidence.isNotEmpty()) {
                        stop(pkg, user)
                        val version = try { version(pkg) } catch (error: Exception) { rethrowConnectionFailure(error); "Unknown version" }
                        checkCancellation()
                        found(GameCandidate(pkg, version = version, evidence = evidence.toList()))
                    }
                    if (incomplete) state = state.copy(skipped = state.skipped + 1)
                } catch (error: DiscoveryCancelled) { throw error }
                catch (error: Exception) {
                    rethrowConnectionFailure(error)
                    state = state.copy(skipped = state.skipped + 1,
                        running = state.running + if (error is AccessFailure && error.kind == AccessFailureKind.GAME_RUNNING) 1 else 0)
                }
                state = state.copy(checked = state.checked + 1)
                progress(state)
            }
            return state
        } finally { cancellation = null }
    }
    private fun rethrowConnectionFailure(error: Exception) {
        if (error is AccessFailure && error.kind in setOf(AccessFailureKind.ROOT_IDENTITY, AccessFailureKind.SESSION_DISCONNECTED,
                AccessFailureKind.TIMEOUT, AccessFailureKind.IO, AccessFailureKind.WRITE_NOT_IDLE, AccessFailureKind.PROCESS_CHECK_FAILED)) throw error
    }
    final override fun backup(packageName: String, user: Int): BackupPayload = reading {
        val snapshot = scan(packageName, user)
        val paths = backupPaths(packageName, user)
        require(paths.size < 128) { "Too many local files; no backup will be created" }
        val files = listOfNotNull(snapshot.prefs).toMutableList()
        var total = files.sumOf { it.bytes.size.toLong() }
        paths.forEach { path ->
            val file = readBackup(path)
            total += file.bytes.size
            require(total <= BackupArchive.MAX_TOTAL_BYTES) { "The local save exceeds the current backup size limit" }
            files += file
        }
        SaveReadConsistency.verify(packageName, user, files, ::stop, ::readBackup)
        BackupPayload(packageName, user, files)
    }
}
