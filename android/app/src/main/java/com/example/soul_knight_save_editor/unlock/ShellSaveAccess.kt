package com.example.soul_knight_save_editor.unlock

import android.util.Base64
import java.util.UUID

/** Fixed privileged file operations, shared by both backends; no public command execution. */
open class ShellSaveAccess(private val executor: RootCommandExecutor, backend: AccessBackend,
    private val helperApk: String? = null,
    private val strategyForPackage: (String) -> ChannelSearchStrategy = ChannelSearchStrategies::forPackage) : BaseSaveAccess(backend) {
    private val pathPattern = SaveLayout.restorablePath
    private val backupPattern = SaveLayout.backupDataPath
    private val directoryPattern = Regex("^/data/(?:user/[0-9]+|data)/[a-zA-Z][a-zA-Z0-9_.]+(?:/(?:files(?:/[a-zA-Z0-9_.-]+)?|shared_prefs))?$")
    private var identity = "Not checked"
    private var ready = false
    private enum class DigestTool { SYSTEM, HELPER }
    private var digestTool: DigestTool? = null
    private val emptySha256 = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
    final override var latestDiagnostic: AccessDiagnostic? = null
        private set
    private fun quote(text: String) = "'" + text.replace("'", "'\\''") + "'"
    final override fun searchStrategy(packageName: String): ChannelSearchStrategy = strategyForPackage(packageName)
    override fun close() { ready = false; digestTool = null; executor.close() }

    private fun context(path: String): Pair<String, Int> {
        val match = Regex("^/data/(?:user/([0-9]+)|data)/([^/]+)(?:/|$)").find(path)
            ?: throw IllegalArgumentException("The path is outside the local save scope")
        val pkg = match.groupValues[2]
        val user = if (match.groupValues[1].isEmpty()) 0 else match.groupValues[1].toIntOrNull()
        require(SaveLayout.packagePattern.matches(pkg) && user != null && user >= 0) { "Invalid package name or Android user ID" }
        return pkg to user
    }
    private fun diagnostic(request: RootCommandRequest, exit: Int?, elapsed: Long, output: String): AccessDiagnostic {
        val safe = if (request.sensitiveOutput) "Merged output containing file contents was omitted" else sanitize(output)
        val mountView = (executor as? NativeRootCommandExecutor)?.diagnosticSuffix.orEmpty()
        return AccessDiagnostic(backend, request.stage, request.packageName, request.user, identity + mountView, exit, elapsed, safe)
            .also { latestDiagnostic = it }
    }
    private fun sanitize(output: String): String {
        if (unsupportedStatLinkOption(output)) return "The old stat does not support the -L option"
        // Only fixed errno/command failure text is shown. Even short account IDs can occur in an operand.
        val reasons = listOf("Permission denied", "Operation not permitted", "No such file or directory", "Not a directory",
            "Input/output error", "Read-only file system", "No space left on device", "Invalid argument", "invalid option",
            "inaccessible or not found", "not found", "Broken pipe", "Operation timed out", "Too many open files")
        val safe = output.take(4096).lineSequence().mapNotNull { line -> reasons.firstOrNull { line.contains(it, true) } }
            .distinct().take(16).joinToString("\n")
        return if (safe.isNotBlank()) safe.take(1536) else if (output.isBlank()) "No merged error output" else "Merged output that could not be safely displayed was omitted"
    }

    private fun result(command: String, stage: String, packageName: String? = null, user: Int? = null,
        input: ByteArray? = null, writing: Boolean = false, sensitive: Boolean = false,
        timeoutMillis: Long? = null): Pair<RootCommandRequest, RootCommandResult> {
        checkCancellation()
        val request = RootCommandRequest(command, input, stage, packageName, user, writing, sensitive,
            remainingReadMillis(timeoutMillis ?: 45_000)) { cancellation?.invoke() == true }
        val output = try { executor.execute(request) } catch (error: RootExecutionFailure) {
            if (error.kind in setOf(AccessFailureKind.IO, AccessFailureKind.SESSION_DISCONNECTED, AccessFailureKind.TIMEOUT)) {
                ready = false
                digestTool = null
            }
            val detail = diagnostic(request, null, error.elapsedMillis, error.mergedOutput)
            val message = when (error.kind) {
                AccessFailureKind.TIMEOUT -> "${backend.label} operation timed out. If writing has already started, check the recovery prompt first."
                AccessFailureKind.SESSION_DISCONNECTED -> "${backend.label} session was interrupted. Reconnect and try again."
                AccessFailureKind.WRITE_NOT_IDLE -> "A write task still has an unconfirmed result; further writes and recovery have been stopped"
                AccessFailureKind.OUTPUT_LIMIT -> "Operation output exceeded the limit; stopped"
                else -> "${backend.label} channel I/O failed. Check the service and device state."
            }
            throw AccessFailure(error.kind, message, detail, error.uncertainWrite, error)
        }
        return request to output
    }
    private fun successful(request: RootCommandRequest, output: RootCommandResult): String {
        if (output.exitCode != 0) {
            val denied = output.mergedOutput.contains("Permission denied", true) || output.mergedOutput.contains("Operation not permitted", true)
            val kind = if (request.stage == "Permission identity check") AccessFailureKind.ROOT_IDENTITY
                else if (denied) AccessFailureKind.TARGET_ACCESS_DENIED else AccessFailureKind.COMMAND_FAILED
            val detail = diagnostic(request, output.exitCode, output.elapsedMillis, output.mergedOutput)
            val message = if (kind == AccessFailureKind.ROOT_IDENTITY) "Unable to check the Root identity. Check the selected channel's authorization"
                else if (denied) "Access to the target save was denied; Root identity and file access are separate check stages"
                else "${request.stage} did not succeed (exit code ${output.exitCode}); see the access diagnostics"
            throw AccessFailure(kind, message, detail)
        }
        diagnostic(request, output.exitCode, output.elapsedMillis, "Operation completed; output omitted")
        return output.mergedOutput
    }
    private fun run(command: String, stage: String, packageName: String? = null, user: Int? = null,
        input: ByteArray? = null, writing: Boolean = false, sensitive: Boolean = false): String {
        val (request, output) = result(command, stage, packageName, user, input, writing, sensitive)
        return successful(request, output)
    }
    final override fun ensureReady() = ensureRoot(null, null)
    private fun ensureRoot(packageName: String?, user: Int?) {
        if (ready) return
        val (request, output) = result("id", "Permission identity check", packageName, user)
        val text = successful(request, output).trim()
        val uid = Regex("(?:^|\\s)uid=([0-9]+)(?:\\([^)]*\\))?(?:\\s|$)").find(text)?.groupValues?.get(1)?.toIntOrNull()
        val gid = Regex("(?:^|\\s)gid=([0-9]+)(?:\\([^)]*\\))?(?:\\s|$)").find(text)?.groupValues?.get(1)?.toIntOrNull()
        identity = "uid=${uid ?: "unknown"} gid=${gid ?: "unknown"}"
        if (uid != 0) {
            val detail = diagnostic(request, output.exitCode, output.elapsedMillis, "The actual execution identity is not UID 0")
            throw AccessFailure(AccessFailureKind.ROOT_IDENTITY, "The actual execution identity of the selected channel is not Root (UID ${uid ?: "unknown"})", detail)
        }
        ready = true
        diagnostic(request, output.exitCode, output.elapsedMillis, "Root identity check passed")
    }
    final override fun assertIdleForRecovery() {
        try { executor.assertIdleForRecovery() } catch (error: RootExecutionFailure) {
            throw AccessFailure(AccessFailureKind.WRITE_NOT_IDLE, "A write task still has an unconfirmed result; recovery is not available yet", latestDiagnostic, true, error)
        }
    }
    private fun canonicalPath(path: String, pkg: String, user: Int, stage: String = "Normalized path check"): String {
        val actual = run("readlink -f ${quote(path)}", stage, pkg, user).trim()
        require(actual == path || actual.replaceFirst("/data/user/0/", "/data/data/") == path.replaceFirst("/data/user/0/", "/data/data/")) { "The save path points outside the allowed scope; stopped" }
        return actual
    }
    private fun canonical(path: String, pkg: String, user: Int): String {
        canonicalPath(path, pkg, user)
        return quote(path)
    }
    private fun checked(path: String, backupOnly: Boolean = false): String {
        require((pathPattern.matches(path) || backupOnly && backupPattern.matches(path)) && !path.contains("..")) { "The path is outside the local save scope" }
        val (pkg, user) = context(path)
        ensureRoot(pkg, user)
        return canonical(path, pkg, user)
    }
    final override fun stop(packageName: String, user: Int) {
        SaveLayout.root(packageName, user)
        ensureRoot(packageName, user)
        val (request, output) = result(GameProcessProbe.COMMAND, "Check target game running state", packageName, user,
            sensitive = true, timeoutMillis = GameProcessProbe.TIMEOUT_MILLIS)
        if (output.exitCode != 0) {
            val detail = diagnostic(request, output.exitCode, output.elapsedMillis, output.mergedOutput)
            throw AccessFailure(AccessFailureKind.PROCESS_CHECK_FAILED, "Unable to confirm the game has exited; save operations stopped. Check the access channel and try again", detail)
        }
        val running = try { GameProcessProbe.isRunning(output.mergedOutput, packageName, user) }
            catch (error: IllegalArgumentException) {
                val detail = diagnostic(request, output.exitCode, output.elapsedMillis, output.mergedOutput)
                throw AccessFailure(AccessFailureKind.PROCESS_CHECK_FAILED, "Unable to fully check the game process; save operations stopped. Check the access channel and try again", detail, cause = error)
            }
        val detail = diagnostic(request, output.exitCode, output.elapsedMillis, output.mergedOutput)
        if (running) throw AccessFailure(AccessFailureKind.GAME_RUNNING, "The selected game is still running. Save and fully exit the game, then try again", detail)
    }
    final override fun exists(directory: String): Boolean {
        require(directoryPattern.matches(directory) && !directory.contains("..")) { "The folder is outside the local save scope" }
        val (pkg, user) = context(directory)
        ensureRoot(pkg, user)
        // C-locale stat reports platform errno; only exact ENOENT/ENOTDIR diagnostics mean absent.
        val (request, output) = result("LC_ALL=C stat -L -c '%F' ${quote(directory)}", "Target directory check", pkg, user)
        if (output.exitCode in 1..2 && unsupportedStatLinkOption(output.mergedOutput)) {
            diagnostic(request, output.exitCode, output.elapsedMillis, output.mergedOutput)
            return legacyDirectoryExists(directory, pkg, user)
        }
        val type = directoryType(request, output, directory) ?: return false
        if (type != "directory") return false
        canonical(directory, pkg, user)
        return true
    }
    private fun legacyDirectoryExists(directory: String, pkg: String, user: Int): Boolean {
        val stage = "Compatible directory check (old stat does not support -L)"
        val (request, output) = result("LC_ALL=C stat -c '%F' ${quote(directory)}", stage, pkg, user)
        val type = directoryType(request, output, directory) ?: return false
        if (type != "directory" && type != "symbolic link") return false
        // Old stat does not follow a final symlink. Resolve it, enforce the same boundary as
        // the primary probe, and inspect the resolved path instead of trusting the link type.
        val actual = canonicalPath(directory, pkg, user, "Compatible path check (old stat does not support -L)")
        if (type == "symbolic link") {
            val (resolvedRequest, resolvedOutput) = result("LC_ALL=C stat -c '%F' ${quote(actual)}", stage, pkg, user)
            return directoryType(resolvedRequest, resolvedOutput, actual) == "directory"
        }
        return true
    }
    private fun directoryType(request: RootCommandRequest, output: RootCommandResult, directory: String): String? {
        if (output.exitCode != 0 && absentDirectory(output, directory)) {
            diagnostic(request, output.exitCode, output.elapsedMillis, "The target directory definitely does not exist, or a path component is not a directory")
            return null
        }
        val type = successful(request, output).trim()
        require(type in setOf("directory", "regular file", "regular empty file", "symbolic link", "fifo", "socket", "character special file", "block special file")) { "Unable to determine the target directory type" }
        return type
    }
    private fun unsupportedStatLinkOption(output: String): Boolean {
        if (output.length > 16 * 1024) return false
        val lines = output.trim().lineSequence().map(String::trim).filter(String::isNotEmpty).toList()
        val errors = setOf("stat: Unknown option L", "stat: Unknown option 'L'", "stat: invalid option -- 'L'",
            "stat: invalid option -- L", "stat: unrecognized option '-L'")
        val help = setOf("See stat --help", "See stat --help for more information.",
            "Try 'stat --help' for more information.", "usage: stat [-f] [-c FORMAT] FILE...",
            "Display status of files or filesystems.", "-f display filesystem status instead of file status",
            "-c Output specified FORMAT string instead of default",
            "The valid format escape sequences for files:", "The valid format escape sequences for filesystems:")
        // Android 7 toybox emits its entire usage text before the final error. Only accept
        // that known help structure plus a single exact L-option error, never operand errors.
        return lines.count { it in errors } == 1 && lines.all { line ->
            line in errors || line in help || Regex("^%[a-zA-Z]\\s+[^\\r\\n]+$").matches(line)
        }
    }
    private fun absentDirectory(output: RootCommandResult, path: String): Boolean {
        if (output.exitCode != 1) return false
        val line = output.mergedOutput.trim()
        val suffix = listOf("No such file or directory", "Not a directory").firstOrNull { line.endsWith(": $it") } ?: return false
        val prefix = line.removeSuffix(": $suffix")
        return prefix in setOf("stat: $path", "stat: '$path'", "stat: cannot stat '$path'", "stat: cannot statx '$path'")
    }
    private fun missingSystemDigest(output: RootCommandResult): Boolean = output.exitCode == 127 &&
        Regex("^(?:(?:/system/bin/)?sh: (?:<stdin>\\[[0-9]+\\]: )?)?sha256sum: (?:not found|inaccessible or not found)$")
            .matches(output.mergedOutput.trim())
    private fun helperCommand(): String {
        val apk = requireNotNull(helperApk) { "The device is missing sha256sum, and the compatibility verification entry point is unavailable" }
        require(apk.startsWith('/') && apk.endsWith(".apk") && apk.length <= 4096 &&
            apk.none { it == '\u0000' || it == '\n' || it == '\r' }) { "Invalid compatible verification entry point" }
        return "CLASSPATH=${quote(apk)} /system/bin/app_process /system/bin com.example.soul_knight_save_editor.unlock.LegacySha256"
    }
    private fun digestCommand(tool: DigestTool, quotedPath: String): String = when (tool) {
        DigestTool.SYSTEM -> "sha256sum $quotedPath"
        DigestTool.HELPER -> "${helperCommand()} $quotedPath"
    }
    private fun digestValue(output: String): String {
        val value = output.trim().substringBefore(' ')
        require(Regex("[a-f0-9]{64}").matches(value)) { "Unrecognized SHA-256 checksum output" }
        return value
    }
    private fun enableHelperDigest(pkg: String, user: Int): DigestTool {
        val (request, output) = result("${helperCommand()} --self-test", "Legacy SHA-256 compatibility self-check", pkg, user)
        require(successful(request, output).trim() == emptySha256) { "Compatible SHA-256 self-check failed; save operations stopped" }
        return DigestTool.HELPER.also { digestTool = it }
    }
    private fun readDigest(path: String, pkg: String, user: Int): String {
        if (digestTool == DigestTool.HELPER)
            return digestValue(run(digestCommand(DigestTool.HELPER, quote(path)), "Compatible read integrity check", pkg, user))
        val (request, output) = result(digestCommand(DigestTool.SYSTEM, quote(path)), "Read integrity check", pkg, user)
        if (missingSystemDigest(output) && helperApk != null) {
            diagnostic(request, output.exitCode, output.elapsedMillis, output.mergedOutput)
            val tool = enableHelperDigest(pkg, user)
            return digestValue(run(digestCommand(tool, quote(path)), "Compatible read integrity check", pkg, user))
        }
        return digestValue(successful(request, output))
    }
    private fun writeDigestTool(pkg: String, user: Int): DigestTool {
        digestTool?.let { return it }
        // Establish support before starting a write. Never replay a transaction to try another tool.
        val (request, output) = result("sha256sum /dev/null", "Write-back SHA-256 read-only self-check", pkg, user)
        if (missingSystemDigest(output) && helperApk != null) {
            diagnostic(request, output.exitCode, output.elapsedMillis, output.mergedOutput)
            return enableHelperDigest(pkg, user)
        }
        require(digestValue(successful(request, output)) == emptySha256) { "System SHA-256 self-check failed; write-back stopped" }
        return DigestTool.SYSTEM.also { digestTool = it }
    }
    final override fun read(path: String) = readFile(path, false)
    final override fun readBackup(path: String) = readFile(path, true)
    private fun readFile(path: String, backupOnly: Boolean): SaveFile {
        val q = checked(path, backupOnly)
        val (pkg, user) = context(path)
        val metadata = run("stat -c '%u:%g %a %s' $q", "Read file metadata", pkg, user).trim().split(Regex("\\s+"))
        require(metadata.size == 3 && Regex("\\d+:\\d+").matches(metadata[0]) && Regex("[0-7]{3,4}").matches(metadata[1])) { "File permissions could not be determined" }
        require(metadata[2].toLong() in 1..UnlockEngine.MAX_BYTES.toLong()) { "File size is outside the recognizable range" }
        val label = run("ls -Zd $q", "Read SELinux context", pkg, user).trim().split(Regex("\\s+")).firstOrNull { it.startsWith("u:object_r:") } ?: ""
        require(label.isEmpty() || Regex("[a-zA-Z0-9_:,.-]+").matches(label))
        val bytes = Base64.decode(run("base64 $q", "Read save contents", pkg, user, sensitive = true), Base64.DEFAULT)
        if (bytes.size.toLong() != metadata[2].toLong())
            throw AccessFailure(AccessFailureKind.SOURCE_CHANGED, "The save changed during reading. Keep the game closed and load again", latestDiagnostic)
        val remoteHash = readDigest(path, pkg, user)
        if (UnlockEngine.sha(bytes) != remoteHash)
            throw AccessFailure(AccessFailureKind.SOURCE_CHANGED, "The save changed during reading. Keep the game closed and load again", latestDiagnostic)
        return SaveFile(path, bytes, metadata[0], metadata[1], label)
    }
    final override fun replace(file: SaveFile, bytes: ByteArray) {
        val target = checked(file.path)
        val (pkg, user) = context(file.path)
        require(bytes.size in 1..UnlockEngine.MAX_BYTES)
        require(Regex("\\d+:\\d+").matches(file.owner) && Regex("[0-7]{3,4}").matches(file.mode))
        require(file.context.isEmpty() || Regex("[a-zA-Z0-9_:,.-]+").matches(file.context))
        val hashTool = writeDigestTool(pkg, user)
        val temp = quote(file.path + ".unlock-" + UUID.randomUUID() + ".tmp")
        val label = if (file.context.isNotEmpty()) "chcon ${quote(file.context)} $temp && " else ""
        val encoded = Base64.encode(bytes, Base64.NO_WRAP)
        val command = "umask 077; test ! -e $temp || exit 1; trap ${quote("rm -f $temp")} EXIT; " +
            "base64 -d > $temp && chown ${file.owner} $temp && chmod ${file.mode} $temp && " + label +
            "_sk_hash=\$(${digestCommand(hashTool, temp)}) && " +
            "test \"\${_sk_hash%% *}\" = '${UnlockEngine.sha(bytes)}' && sync && mv -f $temp $target && sync"
        run(command, "Transaction file replacement", pkg, user, encoded, writing = true, sensitive = true)
    }
    final override fun list(root: String, source: SaveSource): List<String> {
        val (pkg, user) = context(root)
        require(root == SaveLayout.root(pkg, user)) { "Invalid scan root directory" }
        val query = strategyForPackage(pkg).source(source)
        val directory = "$root/${query.directory}"
        if (!exists(directory)) return emptyList()
        val paths = run(query.findCommand(root), "List save locations", pkg, user)
            .lineSequence().map(String::trim).filter(String::isNotEmpty).toList()
        require(paths.size <= 128 && paths.distinct().size == paths.size) { "Too many candidate files, or duplicates; no automatic selection" }
        paths.forEach { path -> require(query.containsPath(root, path)) { "The scan path is outside the target app's scope" } }
        return paths
    }
    final override fun packages(user: Int): String {
        require(user >= 0)
        ensureRoot(null, user)
        return run("pm list packages -3 --user $user", "Search installed game versions", user = user)
    }
    final override fun probePaths(packageName: String, user: Int): List<String> {
        val root = SaveLayout.root(packageName, user)
        val strategy = strategyForPackage(packageName)
        val prefsQuery = strategy.discoveryPrefs
        val dataQuery = strategy.discoveryData
        val prefs = "$root/${prefsQuery.directory}"
        val files = "$root/${dataQuery.directory}"
        val paths = mutableListOf<String>()
        // No pipelines: find/grep errors cannot inherit head's successful exit.
        if (exists(prefs)) {
            // Older Android toybox find rejects the byte suffix in -size ...c. Check bytes
            // with the same stat primitive used by verified reads, before inspecting content.
            val xmls = run(prefsQuery.findCommand(root), "Search XML locations", packageName, user)
                .lineSequence().map(String::trim).filter(String::isNotEmpty).toList()
            require(xmls.size <= 128) { "Too many candidate XML files; automatic search is paused" }
            for (path in xmls) {
                require(prefsQuery.containsPath(root, path)) { "The search path is outside the target app's scope" }
                if (!pathPattern.matches(path) || !prefsQuery.matchesFilename(path.substringAfterLast('/'))) continue
                val q = checked(path)
                val size = run("stat -c '%s' $q", "Check search XML size", packageName, user).trim().toLongOrNull()
                require(size != null && size >= 0) { "XML file size during search could not be determined" }
                if (size == 0L || size >= SaveDiscovery.MAX_XML_BYTES) continue
                val (request, output) = result("grep -l -E 'c[0-9]+_(unlock|skin[0-9]+)' $q", "Check XML search signature", packageName, user)
                if (output.exitCode == 1 && output.mergedOutput.isBlank()) continue
                successful(request, output)
                paths += path
                if (paths.size >= 13) break
            }
        }
        if (exists(files)) {
            val found = run(dataQuery.findCommand(root), "Search data save locations", packageName, user)
                .lineSequence().map(String::trim).filter(String::isNotEmpty).toList()
            require(found.size <= 128) { "Too many candidate data files; automatic search is paused" }
            found.forEach { path -> require(dataQuery.containsPath(root, path)) { "The search path is outside the target app's scope" } }
            paths += found.filter { SaveLayout.editablePath.matches(it) && dataQuery.matchesFilename(it.substringAfterLast('/')) }.take(13)
        }
        return paths.distinct()
    }
    final override fun version(packageName: String): String {
        require(SaveLayout.packagePattern.matches(packageName))
        val user = latestDiagnostic?.takeIf { it.packageName == packageName }?.user
        ensureRoot(packageName, user)
        return run("dumpsys package ${quote(packageName)}", "Read target version", packageName, user).lineSequence()
            .firstOrNull { it.trim().startsWith("versionName=") }?.trim()?.substringAfter("versionName=")?.take(80) ?: "Unknown version"
    }
    final override fun backupPaths(packageName: String, user: Int): List<String> {
        val packageRoot = SaveLayout.root(packageName, user)
        val query = strategyForPackage(packageName).backupData
        val root = "$packageRoot/${query.directory}"
        if (!exists(root)) return emptyList()
        val paths = run(query.findCommand(packageRoot), "List backup source files", packageName, user)
            .lineSequence().map(String::trim).filter(String::isNotEmpty).distinct().sorted().toList()
        require(paths.size < 128) { "Too many local files; no backup will be created" }
        paths.forEach { require(query.containsPath(packageRoot, it) && backupPattern.matches(it)) { "The backup path is outside the target app's scope" } }
        return paths.filter { query.matchesFilename(it.substringAfterLast('/')) }
    }
}
