package com.example.soul_knight_save_editor.unlock

import android.app.Application
import android.content.pm.PackageManager
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

enum class AssistantMode(val label: String) { QUICK("Quick Mode"), EXPERT("Expert Mode"), FREE("Free Edit") }
enum class AssistantPage { WORKSPACE, BACKUPS, SETTINGS }
data class ModeChoices(val quickRoles: Boolean = false, val quickSkins: Boolean = false,
    val quickLevels: Boolean = false, val quickSkills: Boolean = false, val quickPets: Boolean = false,
    val quickWeapons: Boolean = false,
    val expert: UnlockSelection = UnlockSelection(), val quickRelock: Boolean = false) {
    fun weapons(mode: AssistantMode) = mode == AssistantMode.QUICK && quickWeapons
    fun relocking(mode: AssistantMode) = when (mode) {
        AssistantMode.QUICK -> quickRelock
        AssistantMode.EXPERT -> expert.relock
        AssistantMode.FREE -> false
    }
    fun withRelock(mode: AssistantMode, value: Boolean): ModeChoices {
        if (relocking(mode) == value) return this
        return when (mode) {
            AssistantMode.QUICK -> copy(quickRoles = false, quickSkins = false, quickLevels = false,
                quickSkills = false, quickPets = false, quickRelock = value)
            AssistantMode.EXPERT -> copy(expert = UnlockSelection(relock = value))
            AssistantMode.FREE -> this
        }
    }
    fun selection(mode: AssistantMode, catalog: Catalog, relockInventory: RelockInventory? = null): UnlockSelection = when (mode) {
        AssistantMode.FREE -> UnlockSelection()
        AssistantMode.EXPERT -> expert
        AssistantMode.QUICK -> if (quickRelock) UnlockSelection(
            heroes = if (quickRoles) relockInventory?.heroes.orEmpty() else emptySet(),
            skins = if (quickSkins) relockInventory?.skins.orEmpty() else emptySet(),
            skillIds = if (quickSkills) relockInventory?.skills.orEmpty() else emptySet(), relock = true)
        else UnlockSelection(
            if (quickRoles) catalog.heroes.filter { it.unlocked != null }.map { it.index }.toSet() else emptySet(),
            if (quickSkins) catalog.heroes.flatMap { hero -> hero.skins.keys.map { SkinId(hero.index, it) } }.toSet() else emptySet(),
            quickLevels, quickSkills, quickPets)
    }
}
/** A completed transaction has only successes; a rejected/rolled-back transaction has only a failure reason. */
data class ApplyOutcome(
    val succeeded: Boolean,
    val packageName: String,
    val fileCount: Int,
    val successful: List<String>,
    val failed: List<String>
)
data class AssistantState(
    val packageName: String = GameVersions.ORIGINAL,
    val knownGames: List<GameCandidate> = GameVersions.restore(null),
    val accessBackend: AccessBackend = AccessBackend.NATIVE_ROOT,
    val accessStatus: String = "${accessBackend.label}: Permission identity and target folder have not been checked yet.",
    val accessDiagnostic: String = "",
    val mode: AssistantMode? = null,
    val page: AssistantPage = AssistantPage.WORKSPACE,
    val workspaceTab: String = WorkspaceTabs.saves.id,
    val settingsReturnPage: AssistantPage = AssistantPage.WORKSPACE,
    val rememberMode: Boolean = true,
    val personalUseAccepted: Boolean = false,
    val consentPromptVisible: Boolean = true,
    val busy: Boolean = false,
    val discovering: Boolean = false,
    val discoveryProgress: DiscoveryProgress = DiscoveryProgress(),
    val candidates: List<GameCandidate> = emptyList(),
    val discoveryMessage: String = "Installed a different version? Tap Scan to find it.",
    val message: String = "Select a game, then read the save.",
    val snapshot: SaveSnapshot? = null,
    val pinnedTarget: PinnedSaveTarget? = null,
    val accounts: List<String> = emptyList(),
    val dataMode: SaveDataMode? = null,
    val catalog: Catalog? = null,
    val relockInventory: RelockInventory? = null,
    val relockMessage: String = "Load a save first",
    val petStates: List<PetState> = emptyList(),
    val petMessage: String = "Scan pet saves first",
    val choices: ModeChoices = ModeChoices(),
    val progression: List<HeroProgress> = emptyList(),
    val expertItems: ItemChoices = ItemChoices(),
    val expertWeapons: WeaponChoices = WeaponChoices(),
    val weaponStates: List<WeaponState> = emptyList(),
    val weaponSkinInventory: WeaponSkinInventory? = null,
    val weaponSkinMessage: String = "Load weapon skin saves first",
    val quickWeaponSkins: WeaponSkinSelection = WeaponSkinSelection(),
    val expertWeaponSkins: WeaponSkinSelection = WeaponSkinSelection(),
    val weaponEvolutionInventory: WeaponEvolutionInventory? = null,
    val weaponEvolutionMessage: String = "Load weapon evolution saves first",
    val quickWeaponEvolution: WeaponEvolutionSelection = WeaponEvolutionSelection(),
    val expertWeaponEvolution: WeaponEvolutionSelection = WeaponEvolutionSelection(),
    val mythicInventory: MythicInventory? = null,
    val mythicMessage: String = "Load mythic weapon saves first",
    val quickMythic: MythicSelection = MythicSelection(),
    val expertMythic: MythicSelection = MythicSelection(),
    val itemRoot: JsonObject? = null,
    val itemChoices: ItemChoices = ItemChoices(),
    val itemMessage: String = "Scan item saves first",
    val weaponInfo: WeaponInfo? = null,
    val weaponMessage: String = "Scan weapon saves first",
    val preview: SavePlan? = null,
    val previewMode: AssistantMode? = null,
    val previewDataMode: SaveDataMode? = null,
    val applyOutcome: ApplyOutcome? = null,
    val pending: List<String> = emptyList(),
    val pendingPackages: Map<String, String> = emptyMap(),
    val backups: List<String> = emptyList(),
    val originalBackups: List<String> = emptyList(),
    val archives: List<BackupInfo> = emptyList(),
    val backupRecords: List<BackupRecord> = emptyList(),
    val backupNames: Map<String, String> = emptyMap(),
    val backupLimit: Int = 0,
    val folder: String? = null,
    val autoOpenFolder: Boolean = true,
    val openFolderRequest: String? = null,
    val freeFolder: String? = null,
    val freeSnapshot: SaveSnapshot? = null,
    val freeSources: List<FreeSource> = emptyList(),
    val freeSelected: Set<String> = emptySet(),
    val freeAccounts: List<String> = emptyList(),
    val freeAccount: String? = null,
    val freeSession: FreeEditSession? = null,
    val freeReview: FreeImportReview? = null,
    val freeOpenRequest: String? = null,
    val freeOpenDirectory: Boolean = true,
    val freeOpenMime: String = "text/plain",
    val freeOpenDocuments: List<String> = emptyList()
)

fun AssistantState.navigate(target: AssistantPage): AssistantState = copy(
    page = target,
    settingsReturnPage = if (target in setOf(AssistantPage.SETTINGS, AssistantPage.BACKUPS) && page == AssistantPage.WORKSPACE) page else settingsReturnPage,
    preview = null,
    previewMode = null, previewDataMode = null
)

fun AssistantState.selectAccessBackend(backend: AccessBackend): AssistantState {
    require(!busy) { "An operation is in progress. Please wait for it to finish before switching the save access method" }
    require(pending.isEmpty()) { "Please restore the unfinished transaction using the original access method first" }
    if (backend == accessBackend) return this
    return clearLoaded("Switched to ${backend.label}. Please read the save again.", clearTarget = true).copy(
        accessBackend = backend, accessStatus = "${backend.label}: Permission identity and target folder have not been checked yet.",
        accessDiagnostic = "", candidates = emptyList(), discoveryProgress = DiscoveryProgress(), applyOutcome = null)
}

class AssistantModel(application: Application) : AndroidViewModel(application) {
    private val settings = application.getSharedPreferences("assistant-ui", 0)
    private val journalDirectory = File(application.filesDir, "unlock-backups-v1")
    private var device: SaveAccess = createAccess(AccessBackend.entries.firstOrNull {
        it.id == settings.getString("saveAccessBackend", null)
    } ?: AccessBackend.NATIVE_ROOT)
    private var repository = SaveRepository(journalDirectory, device)
    private fun createAccess(backend: AccessBackend): SaveAccess = when (backend) {
        AccessBackend.NATIVE_ROOT -> GuardedNativeSaveAccess(RootStorage(helperApk = getApplication<Application>().applicationInfo.sourceDir), NativeWriteGuard(
            { android.provider.Settings.Global.getInt(getApplication<Application>().contentResolver, android.provider.Settings.Global.BOOT_COUNT, -1) },
            { settings.getInt("nativeWriteBoot", -1) },
            { boot ->
                val edit = settings.edit()
                if (boot == null) edit.remove("nativeWriteBoot") else edit.putInt("nativeWriteBoot", boot)
                check(edit.commit()) { "Could not save the Native Root write task state; writing has stopped" }
            }))
        AccessBackend.SHIZUKU_ROOT -> ShizukuSaveAccess(getApplication()) {
            viewModelScope.launch {
                val shizuku = device as? ShizukuSaveAccess ?: return@launch
                if (!shizuku.connected) state = state.clearLoaded("The Shizuku access context has changed. Please check the status and read again.", clearTarget = true)
                state = state.copy(accessStatus = shizuku.statusString, preview = null, previewMode = null, previewDataMode = null)
            }
        }
    }
    private val archiveDirectory = File(application.filesDir, "export-backups-v1")
    private val backupCatalog = BackupCatalog(File(application.filesDir, "backup-labels-v1.jsonl"))
    private val freeStore = FreeEditStore(File(application.filesDir, "free-edit-sessions-v1"))
    private var relockContext: Pair<RelockScope, List<RelockOriginal>>? = null
    private val searchCancelled = AtomicBoolean(false)
    var state by mutableStateOf(AssistantState(
        accessBackend = device.backend,
        packageName = settings.getString("package", null)?.takeIf(SaveLayout.packagePattern::matches) ?: GameVersions.ORIGINAL,
        knownGames = GameVersions.restore(settings.getString("knownGameVersions", null), settings.getString("package", null)),
        mode = settings.getString("mode", null)?.let { runCatching { AssistantMode.valueOf(it) }.getOrNull() },
        rememberMode = settings.getBoolean("rememberMode", true),
        personalUseAccepted = settings.getBoolean("personalUseAcceptedV1", false),
        consentPromptVisible = !settings.getBoolean("personalUseAcceptedV1", false),
        folder = settings.getString("folder", null), autoOpenFolder = settings.getBoolean("autoOpenFolder", true),
        backupLimit = settings.getInt("backupLimit", 0).coerceAtLeast(0),
        freeFolder = settings.getString("freeFolder", null),
        pending = repository.pending(), pendingPackages = repository.pending().associateWith(repository::packageName),
        backups = repository.completed(settings.getString("package", "com.ChillyRoom.DungeonShooter")),
        originalBackups = repository.exportable(settings.getString("package", "com.ChillyRoom.DungeonShooter"))))
        private set
    init { work {
        refreshBackups()
        if (state.mode == AssistantMode.FREE) state = state.copy(workspaceTab = WorkspaceTabs.free.id)
        if (state.mode == AssistantMode.FREE) settings.getString("freeSession", null)?.let { id ->
            val session = withContext(Dispatchers.IO) { runCatching { freeStore.load(id) } }
            if (session.isSuccess && session.getOrThrow().snapshot.packageName == state.packageName)
                state = state.copy(freeSession = session.getOrThrow())
            else if (session.isFailure) state = state.copy(message = "Could not read the last Free Edit record: ${session.exceptionOrNull()?.message}")
        }
    } }

    private suspend fun refreshBackups(prune: Boolean = false) {
        val result = withContext(Dispatchers.IO) {
            fun collectRecords(archives: List<BackupInfo>) = repository.history() + archives.map {
                BackupRecord("archive:${it.file.name}", it.packageName, it.createdAt, it.count, it.kind)
            }
            var archives = BackupArchive.list(archiveDirectory)
            var records = collectRecords(archives)
            // Allocate labels before pruning so the sequence never moves backwards.
            backupCatalog.names(records)
            if (prune && repository.pending().isEmpty()) {
                BackupCatalog.excess(records, state.backupLimit).forEach { record ->
                    if (record.key.startsWith("transaction:")) repository.delete(record.key.removePrefix("transaction:"))
                    else {
                        val file = archives.single { "archive:${it.file.name}" == record.key }.file
                        require(file.canonicalFile.parentFile == archiveDirectory.canonicalFile)
                        check(file.delete()) { "Could not delete the old backup" }
                    }
                }
                archives = BackupArchive.list(archiveDirectory)
                records = collectRecords(archives)
            }
            Triple(archives, records.sortedByDescending { it.createdAt }, backupCatalog.names(records))
        }
        state = state.copy(archives = result.first, backupRecords = result.second, backupNames = result.third)
    }

    private fun work(onFailure: ((Exception) -> Unit)? = null, block: suspend () -> Unit) {
        if (state.busy) return
        val operationDevice = device
        val operationRepository = repository
        var failureDiagnostic: String? = null
        state = state.copy(busy = true, preview = null, previewMode = null, previewDataMode = null)
        viewModelScope.launch {
            var succeeded = false
            try { block(); succeeded = true } catch (error: Exception) {
                failureDiagnostic = generateSequence<Throwable>(error) { it.cause }
                    .filterIsInstance<AccessFailure>().firstOrNull { it.diagnostic != null }?.diagnostic?.let {
                        it.copy(packageName = it.packageName ?: state.packageName,
                            user = it.user ?: android.os.Process.myUid() / 100000).render()
                    }
                state = state.afterStorageFailure(error)
                if (operationDevice.backend == AccessBackend.NATIVE_ROOT && generateSequence<Throwable>(error) { it.cause }
                        .any { it is AccessFailure && it.kind == AccessFailureKind.ROOT_IDENTITY }) {
                    state = state.copy(accessStatus = "Native Root: The permission identity check failed this time. Please check the permission grant and try again.")
                }
                onFailure?.invoke(error)
            } finally {
                val diagnostic = failureDiagnostic ?: operationDevice.latestDiagnostic?.render().orEmpty()
                val accessStatus = if (operationDevice is ShizukuSaveAccess) {
                    operationDevice.statusString + if (state.snapshot != null && operationDevice.connected) "; current target folder and save read verified." else "; the target folder has not passed this read verification yet."
                } else state.accessStatus
                withContext(NonCancellable) {
                    try {
                        try { withContext(Dispatchers.IO) { operationDevice.close() } }
                        catch (error: Exception) { state = state.copy(message = state.message + "\nCould not finish cleaning up the access channel: ${error.message}") }
                        try { refreshBackups(prune = succeeded) }
                        catch (error: Exception) { state = state.copy(message = state.message + "\nCould not finish updating the backup list and retention limit: ${error.message}") }
                        val records = withContext(Dispatchers.IO) {
                            val pending = operationRepository.pending()
                            Triple(pending.associateWith(operationRepository::packageName),
                                operationRepository.completed(state.packageName), operationRepository.exportable(state.packageName))
                        }
                        state = state.copy(pending = records.first.keys.toList(), pendingPackages = records.first,
                            backups = records.second, originalBackups = records.third)
                    } catch (error: Exception) {
                        state = state.copy(message = state.message + "\nCould not finish reading the backup status: ${error.message}")
                    } finally {
                        state = state.copy(busy = false, discovering = false, accessStatus = accessStatus,
                            accessDiagnostic = diagnostic.ifEmpty { state.accessDiagnostic })
                    }
                }
            }
        }
    }
    fun accessBackend(backend: AccessBackend) {
        if (state.busy || state.pending.isNotEmpty()) {
            notice(if (state.busy) "An operation is in progress. Please wait for it to finish before switching the save access method" else "Please restore the unfinished transaction using the original access method first")
            return
        }
        if (backend == device.backend) return
        val old = device
        state = state.selectAccessBackend(backend).copy(busy = true)
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { if (old is ShizukuSaveAccess) old.dispose() else old.close() }
                device = createAccess(backend)
                repository = SaveRepository(journalDirectory, device)
                settings.edit().putString("saveAccessBackend", backend.id).apply()
            } catch (error: Exception) {
                device = old
                state = state.copy(accessBackend = old.backend, message = error.message ?: "Failed to switch the access method. Please try again")
            } finally { state = state.copy(busy = false) }
        }
    }
    fun checkAccess(requestPermission: Boolean = false) = work(onFailure = { error ->
        if (device.backend == AccessBackend.NATIVE_ROOT) state = state.copy(
            accessStatus = "Native Root: Check did not finish; ${error.message ?: "check the channel status and try again"}")
    }) {
        val selected = device
        val status = withContext(Dispatchers.IO) {
            if (selected is ShizukuSaveAccess) {
                if (requestPermission) selected.requestPermission()
                if (!requestPermission) selected.ensureReady()
                selected.checkStatus()
            } else {
                selected.ensureReady()
                "Native Root: Execution identity UID 0 confirmed; target folder not checked yet."
            }
        }
        state = state.copy(accessStatus = status, message = status)
    }
    fun hasDiscoveredCheer() = settings.getBoolean("showcheerDiscoveredV1", false)
    fun markCheerDiscovered() { settings.edit().putBoolean("showcheerDiscoveredV1", true).apply() }
    fun chooseMode(mode: AssistantMode) {
        if (state.busy) return
        settings.edit().apply { if (state.rememberMode) putString("mode", mode.name) else remove("mode") }.apply()
        state = state.copy(mode = mode, page = AssistantPage.WORKSPACE, settingsReturnPage = AssistantPage.WORKSPACE,
            workspaceTab = if (mode == AssistantMode.FREE) WorkspaceTabs.free.id else if (state.snapshot == null || state.workspaceTab == WorkspaceTabs.free.id) WorkspaceTabs.saves.id else state.workspaceTab,
            preview = null, previewMode = null, previewDataMode = null)
    }
    fun rememberMode(value: Boolean) {
        settings.edit().putBoolean("rememberMode", value).apply {
            if (!value) remove("mode") else state.mode?.let { putString("mode", it.name) }
        }.apply()
        state = state.copy(rememberMode = value)
    }
    fun guide() { if (!state.busy) state = state.copy(mode = null, page = AssistantPage.WORKSPACE,
        settingsReturnPage = AssistantPage.WORKSPACE, preview = null, previewMode = null, previewDataMode = null) }
    fun page(page: AssistantPage) {
        if (!state.busy) state = state.navigate(page)
    }
    fun tab(tab: WorkspaceTab) { if (!state.busy) state = state.selectTab(tab) }
    fun back() {
        if (state.busy) return
        when (state.page) {
            AssistantPage.BACKUPS -> page(AssistantPage.SETTINGS)
            AssistantPage.SETTINGS -> page(state.settingsReturnPage)
            AssistantPage.WORKSPACE -> guide()
        }
    }
    fun notice(message: String) { state = state.copy(message = message) }
    fun packageName(value: String) {
        if (!state.busy) {
            val target = value.trim()
            require(SaveLayout.packagePattern.matches(target)) { "Invalid game package name" }
            if (target == state.packageName) return
            if (state.pending.isNotEmpty()) { notice("Please restore the unfinished transaction before switching the game version."); return }
            val games = GameVersions.add(state.knownGames, GameCandidate(target, evidence = emptyList()))
            settings.edit().putString("package", target).putString("knownGameVersions", GameVersions.encode(games)).apply()
            state = state.selectPackage(target).copy(knownGames = games,
                backups = repository.completed(target), originalBackups = repository.exportable(target))
        }
    }
    private fun rememberGame(candidate: GameCandidate) {
        val games = GameVersions.add(state.knownGames, candidate)
        settings.edit().putString("knownGameVersions", GameVersions.encode(games)).apply()
        state = state.copy(knownGames = games)
    }
    suspend fun refreshGameVersions() {
        val packages = state.knownGames.map { it.packageName }
        val manager = getApplication<Application>().packageManager
        val versions = withContext(Dispatchers.IO) {
            packages.associateWith { pkg ->
                try {
                    manager.getPackageInfo(pkg, 0).versionName
                } catch (_: PackageManager.NameNotFoundException) {
                    null
                } catch (_: SecurityException) {
                    null
                }
            }
        }
        val games = GameVersions.refreshVersions(state.knownGames, versions)
        if (games != state.knownGames) {
            settings.edit().putString("knownGameVersions", GameVersions.encode(games)).apply()
            state = state.copy(knownGames = games)
        }
    }
    fun discover() {
        if (state.busy) return
        searchCancelled.set(false)
        work {
            state = state.copy(discovering = true, candidates = emptyList(), discoveryProgress = DiscoveryProgress(),
                discoveryMessage = "Scanning…")
            try {
                val progress = withContext(Dispatchers.IO) {
                    device.discover(android.os.Process.myUid() / 100000, state.packageName, getApplication<Application>().packageName,
                        searchCancelled::get,
                        { update -> viewModelScope.launch { state = state.copy(discoveryProgress = update) } },
                        { candidate ->
                            val label = runCatching {
                                val manager = getApplication<Application>().packageManager
                                manager.getApplicationLabel(manager.getApplicationInfo(candidate.packageName, 0)).toString()
                            }.getOrDefault(candidate.packageName)
                            viewModelScope.launch {
                                val found = candidate.copy(label = label)
                                rememberGame(found)
                                state = state.copy(candidates = state.candidates.filterNot { it.packageName == found.packageName } + found)
                            }
                        })
                }
                state = state.copy(discoveryProgress = progress, discoveryMessage = (if (progress.checked < progress.total) "Search hit the time limit; checked ${progress.checked}/${progress.total} apps. " else "Search complete. ") +
                    "Please choose the version you want to modify." +
                    (if (progress.running > 0) " Skipped ${progress.running} apps that still have a running process; please quit the matching game and try again." else "") +
                    (if (progress.skipped > progress.running) " ${progress.skipped - progress.running} more apps could not be fully checked." else ""))
            } catch (_: DiscoveryCancelled) {
                state = state.copy(discoveryMessage = "Search cancelled. You can still choose from the candidates found.")
            } catch (error: Exception) {
                state = state.copy(discoveryMessage = error.message ?: "Search did not finish. Please check Root access or enter the package name manually.")
            }
        }
    }
    fun cancelDiscovery() { if (state.discovering) searchCancelled.set(true) }
    override fun onCleared() {
        searchCancelled.set(true)
        val selected = device
        // Closing a shell or IPC connection may block; the lifecycle callback stays on main.
        java.util.concurrent.Executors.newSingleThreadExecutor().let { executor ->
            executor.submit { if (selected is ShizukuSaveAccess) selected.dispose() else selected.close() }
            executor.shutdown()
        }
        super.onCleared()
    }
    fun scan() = work {
        require(state.pending.isEmpty()) { "Please restore the unfinished write-back on the Backups page first" }
        state = state.clearLoaded("Reading save…", clearTarget = true)
        val snapshot = withContext(Dispatchers.IO) { device.scan(state.packageName.trim(), android.os.Process.myUid() / 100000) }
        val accounts = withContext(Dispatchers.Default) { EditEngine.accounts(snapshot) }
        state = state.copy(snapshot = snapshot, accounts = accounts,
            accessStatus = "${device.backend.label}: Execution identity UID 0 confirmed; current target folder and save read verified.")
        if (accounts.size == 1) loadAccount(accounts.single()) else state = state.copy(message = "Please choose the account you want to modify.")
    }
    fun refresh() = work {
        require(state.pending.isEmpty()) { "Please restore the unfinished changes first" }
        try { rereadTarget(clearDrafts = true); state = state.copy(message = "Save refreshed.") }
        catch (error: Exception) { state = state.clearLoaded("Refresh failed: ${error.message}. You can retry the refresh, or search for the save again."); throw IllegalStateException(state.message, error) }
    }
    private suspend fun rereadTarget(clearDrafts: Boolean) {
        val target = requireNotNull(state.pinnedTarget) { "Please read the save and choose an account first" }
        val snapshot = withContext(Dispatchers.IO) { device.refresh(target) }
        state = state.copy(snapshot = snapshot, accounts = withContext(Dispatchers.Default) { EditEngine.accounts(snapshot) })
        loadAccount(target.account, clearDrafts)
    }
    private suspend fun refreshAfterWrite(): Boolean = try {
        rereadTarget(clearDrafts = true)
        true
    } catch (error: Exception) {
        state = state.clearLoaded("Changes applied, but refresh failed: ${error.message}. Please refresh or search for the save again.")
        false
    }
    private fun dataModeKey(snapshot: SaveSnapshot, account: String) =
        "saveDataMode:${snapshot.packageName}:${snapshot.user}:$account"

    fun dataMode(mode: SaveDataMode) {
        if (state.busy || state.pending.isNotEmpty()) return
        val snapshot = state.snapshot ?: return
        val account = state.catalog?.account ?: return
        if (mode == state.dataMode) return
        work {
            loadAccount(account, selectedDataMode = mode)
            check(settings.edit().putString(dataModeKey(snapshot, account), mode.name).commit()) { "Could not save the save format selection" }
            state = state.copy(message = "Switched to ${mode.label} ${mode.extension}; pending changes have been cleared.")
        }
    }

    private suspend fun loadAccount(account: String, clearDrafts: Boolean = true, selectedDataMode: SaveDataMode? = null) {
        val snapshot = requireNotNull(state.snapshot)
        require(account in state.accounts)
        val dataMode = selectedDataMode ?: settings.getString(dataModeKey(snapshot, account), null)
            ?.let { runCatching { SaveDataMode.valueOf(it) }.getOrNull() } ?: SaveDataMode.initial(snapshot, account)
        if (dataMode == null) {
            state = state.clearLoaded("Both old and new saves are present, so the read configuration cannot be determined. Please choose the save format to edit first.")
                .copy(snapshot = snapshot, accounts = EditEngine.accounts(snapshot),
                    pinnedTarget = PinnedSaveTarget.from(snapshot, account),
                    catalog = Catalog(EditEngine.accounts(snapshot), account, emptyList(), true))
            relockContext = null
            return
        }
        val report = withContext(Dispatchers.Default) { SaveInspector.inspect(snapshot, account, dataMode) }
        val characters = report.characters
        val items = report.items
        val future = items.getOrNull()?.let(ItemEngine::isFuture) == true
        val pets = report.pets
        val weapons = report.weapons.map { states -> WeaponInfo(states.size, states.count { it.missing }) }
        val weaponSkins = report.weaponSkins
        val evolution = report.weaponEvolution
        val mythic = report.mythic
        val catalog = characters.getOrNull() ?: Catalog(state.accounts, account, emptyList(), true)
        relockContext = null
        val relock = withContext(Dispatchers.IO) {
            runCatching {
                val scope = relockScope(snapshot)
                val sources = RelockSources.load(snapshot, account, repository, state.archives)
                val inventory = RelockEngine.inspect(snapshot.game?.bytes, requireNotNull(snapshot.prefs) { "No hero XML" }.bytes,
                    account, scope, sources.originals)
                Triple(scope to sources.originals, inventory, sources)
            }
        }
        relock.getOrNull()?.let { relockContext = it.first }
        state = state.copy(dataMode = dataMode, pinnedTarget = PinnedSaveTarget.from(snapshot, account), progression = report.progression.getOrNull().orEmpty(), weaponStates = report.weapons.getOrNull().orEmpty(), expertItems = if (clearDrafts) ItemChoices() else state.expertItems, expertWeapons = if (clearDrafts) WeaponChoices() else state.expertWeapons, catalog = catalog, petStates = pets.getOrNull().orEmpty(),
            relockInventory = relock.getOrNull()?.second,
            relockMessage = relock.fold({ (_, _, sources) ->
                (if (sources.sourceCount > 0) "Checked ${sources.sourceCount} original backup files; pre-unlock values are restored first." else "No pre-unlock originals available; checked the applicable references for the current game and skipped entries with unknown lock values.") +
                    (if (sources.skippedBackups > 0) " ${sources.skippedBackups} backups failed verification and were skipped." else "")
            }, { "Re-lock is currently unavailable: ${it.message ?: "reference read failed"}" }),
            petMessage = if (pets.isFailure) pets.exceptionOrNull()?.message ?: "Failed to read pets"
                else if (pets.getOrThrow().isEmpty()) "This save has no pets to modify right now." else "You can change ${pets.getOrThrow().size} pets.",
            choices = if (clearDrafts) ModeChoices() else state.choices, itemRoot = items.getOrNull(), itemChoices = if (clearDrafts) ItemChoices() else state.itemChoices,
            itemMessage = items.fold({ root ->
                if (future) "New-format save: you can change ${ItemEngine.existingEntries(root).size} existing known materials and vouchers." else "Items are ready."
            }, { it.message ?: "Failed to read items" }),
            weaponInfo = weapons.getOrNull(),
            weaponMessage = weapons.fold({
                if (future) "New-format save: you can change the existing acquisition counts of ${it.total} known weapons." else "You can change the acquisition count for ${it.total} weapons."
            }, { it.message ?: "Failed to read weapon acquisition counts" }),
            weaponSkinInventory = weaponSkins.getOrNull(),
            weaponSkinMessage = weaponSkins.fold({ "Checked ${it.states.sumOf { state -> state.skins.size }} skins · ${it.states.size} weapons." },
                { it.message ?: "Failed to read weapon skins" }),
            quickWeaponSkins = if (clearDrafts) WeaponSkinSelection() else state.quickWeaponSkins,
            expertWeaponSkins = if (clearDrafts) WeaponSkinSelection() else state.expertWeaponSkins,
            weaponEvolutionInventory = evolution.getOrNull(),
            weaponEvolutionMessage = evolution.fold({ "Checked ${it.states.size} evolvable weapons." }, { it.message ?: "Failed to read weapon evolution data" }),
            quickWeaponEvolution = if (clearDrafts) WeaponEvolutionSelection() else state.quickWeaponEvolution,
            expertWeaponEvolution = if (clearDrafts) WeaponEvolutionSelection() else state.expertWeaponEvolution,
            mythicInventory = mythic.getOrNull(),
            mythicMessage = mythic.fold({ "Checked ${it.states.size} mythic weapons." }, { it.message ?: "Failed to read mythic weapons" }),
            quickMythic = if (clearDrafts) MythicSelection() else state.quickMythic,
            expertMythic = if (clearDrafts) MythicSelection() else state.expertMythic,
            preview = null, previewMode = null, previewDataMode = null,
            message = if (characters.isFailure) "Heroes are temporarily unavailable: ${characters.exceptionOrNull()?.message}"
                else "Save is ready. You can start editing.")
    }
    private fun relockScope(snapshot: SaveSnapshot): RelockScope {
        val info = runCatching { getApplication<Application>().packageManager.getPackageInfo(snapshot.packageName, 0) }.getOrNull()
        @Suppress("DEPRECATION")
        val code = info?.let { if (android.os.Build.VERSION.SDK_INT >= 28) it.longVersionCode.let { n ->
            if (n in 0..Int.MAX_VALUE.toLong()) n.toInt() else -1
        } else it.versionCode }
        return RelockScope(snapshot.packageName, snapshot.user, info?.versionName, code)
    }
    fun account(account: String) = work { loadAccount(account) }
    fun select(selection: UnlockSelection) { if (!state.busy && state.mode == AssistantMode.EXPERT) state = state.copy(choices = state.choices.copy(expert = selection), preview = null, previewMode = null, previewDataMode = null) }
    fun characterRelock(value: Boolean) {
        val mode = state.mode ?: return
        if (!state.busy && mode != AssistantMode.FREE)
            state = state.copy(choices = state.choices.withRelock(mode, value), preview = null, previewMode = null, previewDataMode = null)
    }
    fun quick(roles: Boolean = state.choices.quickRoles, skins: Boolean = state.choices.quickSkins,
        levels: Boolean = state.choices.quickLevels, skills: Boolean = state.choices.quickSkills,
        pets: Boolean = state.choices.quickPets) {
        if (!state.busy && state.mode == AssistantMode.QUICK) state = state.copy(choices = state.choices.copy(quickRoles = roles, quickSkins = skins,
            quickLevels = levels, quickSkills = skills, quickPets = pets), preview = null, previewMode = null, previewDataMode = null)
    }
    fun items(choices: ItemChoices) {
        if (!state.busy && state.mode == AssistantMode.QUICK && state.itemRoot != null)
            state = state.copy(itemChoices = choices, preview = null, previewMode = null, previewDataMode = null)
    }
    fun expertItems(choices: ItemChoices) {
        if (!state.busy && state.mode == AssistantMode.EXPERT && state.itemRoot != null)
            state = state.copy(expertItems = choices, preview = null, previewMode = null, previewDataMode = null)
    }
    fun expertWeapons(choices: WeaponChoices) {
        if (!state.busy && state.mode == AssistantMode.EXPERT && state.weaponInfo != null)
            state = state.copy(expertWeapons = choices, preview = null, previewMode = null, previewDataMode = null)
    }
    fun weaponSkins(selection: WeaponSkinSelection) {
        if (state.busy || state.weaponSkinInventory == null) return
        state = when (state.mode) {
            AssistantMode.QUICK -> state.copy(quickWeaponSkins = selection, preview = null, previewMode = null, previewDataMode = null)
            AssistantMode.EXPERT -> state.copy(expertWeaponSkins = selection, preview = null, previewMode = null, previewDataMode = null)
            else -> return
        }
    }
    fun weaponEvolution(selection: WeaponEvolutionSelection) {
        if (state.busy || state.weaponEvolutionInventory == null) return
        state = when (state.mode) {
            AssistantMode.QUICK -> state.copy(quickWeaponEvolution = selection, preview = null, previewMode = null, previewDataMode = null)
            AssistantMode.EXPERT -> state.copy(expertWeaponEvolution = selection, preview = null, previewMode = null, previewDataMode = null)
            else -> return
        }
    }
    fun mythic(selection: MythicSelection) {
        if (state.busy || state.mythicInventory == null) return
        state = when (state.mode) {
            AssistantMode.QUICK -> state.copy(quickMythic = selection, preview = null, previewMode = null, previewDataMode = null)
            AssistantMode.EXPERT -> state.copy(expertMythic = selection, preview = null, previewMode = null, previewDataMode = null)
            else -> return
        }
    }
    fun itemGroup(group: String, undo: Boolean = false) {
        val root = state.itemRoot ?: return
        if (state.busy || state.mode != AssistantMode.QUICK) return
        runCatching { ItemDrafts.step(root, state.itemChoices, group, undo) }.onSuccess(::items)
            .onFailure { notice(it.message ?: "Category increment was not added") }
    }
    fun weapons(value: Boolean) {
        if (!state.busy && state.mode == AssistantMode.QUICK && state.weaponInfo != null)
            state = state.copy(choices = state.choices.copy(quickWeapons = value), preview = null, previewMode = null, previewDataMode = null)
    }
    fun addItem(key: ItemKey) {
        val root = state.itemRoot ?: return
        if (state.busy || state.mode != AssistantMode.QUICK) return
        runCatching {
            require(ItemCatalog.byKey[key]?.kind == ItemKind.QUANTITY)
            val actions = state.itemChoices.actions
            val delta = (actions.increments[key] ?: 0).toLong() + 1000
            require(ItemEngine.quantity(root, key).toLong() + delta <= Int.MAX_VALUE) { "Adding more would exceed the integer range" }
            items(state.itemChoices.copy(actions = actions.copy(increments = actions.increments + (key to delta.toInt()))))
        }.onFailure { notice(it.message ?: "This item's quantity format is not supported") }
    }
    fun clearItem(key: ItemKey) {
        items(state.itemChoices.copy(actions = state.itemChoices.actions.copy(increments = state.itemChoices.actions.increments - key)))
    }
    fun acceptPersonalUse() {
        if (settings.edit().putBoolean("personalUseAcceptedV1", true).commit())
            state = state.copy(personalUseAccepted = true, consentPromptVisible = false)
        else state = state.copy(message = "Could not save the personal use confirmation. Please check the app's storage.")
    }
    fun declinePersonalUse() { state = state.copy(consentPromptVisible = false, preview = null, previewMode = null, previewDataMode = null) }
    fun requestConsent() { state = state.copy(consentPromptVisible = true) }
    fun preview() = work {
        require(state.personalUseAccepted) { "Please confirm this is only for your own local save first" }
        require(state.pending.isEmpty()) { "Please restore the unfinished changes first" }
        val dataMode = requireNotNull(state.dataMode) { "Please choose the .data or .data.new format on the Saves page first" }
        try { rereadTarget(clearDrafts = false) }
        catch (error: Exception) {
            state = state.clearLoaded("Failed to read the current save: ${error.message}. Please refresh or search again.")
            throw IllegalStateException(state.message, error)
        }
        if (state.dataMode != dataMode) {
            state.catalog?.account?.let { loadAccount(it, clearDrafts = true) }
            error("The game read configuration has changed and pending changes have been cleared. Please check the save format and choose again.")
        }
        val snapshot = requireNotNull(state.snapshot)
        val catalog = requireNotNull(state.catalog)
        val mode = requireNotNull(state.mode)
        val selection = state.choices.selection(mode, catalog, state.relockInventory)
        val items = state.itemsFor(mode).selection()
        val patch = withContext(Dispatchers.Default) { EditEngine.preview(snapshot, catalog.account, selection, items, state.weaponsFor(mode), state.weaponSkinsFor(mode),
            state.weaponEvolutionFor(mode), state.mythicFor(mode),
            relockScope = relockContext?.first, relockOriginals = relockContext?.second.orEmpty(), dataMode = dataMode) }
        if (patch.outputs.isEmpty()) state = state.copy(message = if (selection.relock) {
            "There are no re-lock changes to write back. " + patch.changes.take(5).joinToString("; ") +
                (if (patch.changes.isEmpty()) "Please see the keep and skip notes on the Re-lock page." else "")
        } else "Nothing you selected has changed; no write is needed.")
        else state = state.copy(preview = patch, previewMode = mode, previewDataMode = dataMode)
    }
    fun dismiss() { if (!state.busy) state = state.copy(preview = null, previewMode = null, previewDataMode = null) }
    fun dismissApplyOutcome() { if (!state.busy) state = state.copy(applyOutcome = null) }
    fun apply() {
        if (!state.personalUseAccepted) { state = state.copy(preview = null, previewMode = null, previewDataMode = null, message = "Please confirm this is only for your own local save first"); return }
        val patch = state.preview ?: return
        val snapshot = (if (state.previewMode == AssistantMode.FREE) state.freeSession?.snapshot else state.snapshot) ?: return
        if (state.previewMode != state.mode) { dismiss(); return }
        if (state.previewMode != AssistantMode.FREE && state.previewDataMode != state.dataMode) { dismiss(); return }
        work(onFailure = { error ->
            state = state.copy(applyOutcome = ApplyOutcome(false, snapshot.packageName, 0,
                emptyList(), listOf(error.message ?: "Write-back did not finish; please check the backup status")))
        }) {
            withContext(Dispatchers.IO) { repository.apply(snapshot, patch) }
            if (state.previewMode == AssistantMode.FREE || state.mode == AssistantMode.FREE) {
                settings.edit().remove("freeSession").apply()
                state = state.clearLoaded("Free Edit changes written back. To make more changes, please read and export again.", clearTarget = true).copy(
                    freeSession = null, freeReview = null, freeSnapshot = null, freeSources = emptyList(), freeSelected = emptySet(),
                    applyOutcome = ApplyOutcome(true, snapshot.packageName, patch.outputs.size, patch.changes, emptyList()))
                return@work
            }
            val refreshed = refreshAfterWrite()
            state = state.copy(page = AssistantPage.WORKSPACE,
                applyOutcome = ApplyOutcome(true, snapshot.packageName, patch.outputs.size, patch.changes.toList(), emptyList()),
                message = if (refreshed) "Changes applied and the save has been refreshed. You can keep editing." else state.message)

        }
    }
    fun restore(id: String, recovery: Boolean) = work {
        val dataMode = if (recovery) SaveDataMode.LEGACY else requireNotNull(state.dataMode) { "Please choose the save format to restore on the Saves page first" }
        withContext(Dispatchers.IO) { if (recovery) repository.recover(id) else repository.restore(id, dataMode) }
        if (state.pinnedTarget?.packageName == repository.packageName(id)) {
            val refreshed = refreshAfterWrite()
            if (refreshed) state = state.copy(message = "Restored and the save has been refreshed. You can keep editing.")
        } else state = state.clearLoaded("Original save restored.")
    }
    fun restoreBackup(key: String, dataMode: SaveDataMode = state.dataMode ?: SaveDataMode.LEGACY) = work {
        val record = state.backupRecords.singleOrNull { it.key == key } ?: error("Backup not found. Please refresh the list")
        require(record.packageName == state.packageName) { "Please choose the game version that matches the backup first" }
        withContext(Dispatchers.IO) {
            val user = android.os.Process.myUid() / 100000
            if (key.startsWith("transaction:")) {
                val id = key.removePrefix("transaction:")
                require(repository.originals(id).user == user) { "This backup belongs to another Android user and cannot be restored directly" }
                repository.restore(id, dataMode)
            } else {
                val info = state.archives.single { "archive:${it.file.name}" == key }
                require(info.file.canonicalFile.parentFile == archiveDirectory.canonicalFile)
                val payload = BackupArchive.read(info.file)
                require(payload.packageName == state.packageName && payload.user == user) { "The backup does not match the current game or Android user" }
                val fallback = if (payload.files.none { it.path.contains("/shared_prefs/") }) device.scan(payload.packageName, payload.user).prefs?.path else null
                repository.restore(payload, fallback, dataMode)
            }
        }
        state = state.clearLoaded("Save restored. " + if (dataMode == SaveDataMode.MODERN)
            "The read switch was restored to the backup's original value instead of being forced to zero. Please read the save again." else "The existing read switch has been set to 0. Please read the save again.", clearTarget = true)
    }
    fun renameBackup(key: String, name: String) = work {
        require(state.backupRecords.any { it.key == key }) { "Backup not found" }
        withContext(Dispatchers.IO) { backupCatalog.rename(key, name) }
        state = state.copy(message = "Backup renamed.")
    }
    fun backupLimit(value: String) = work {
        val limit = value.trim().ifEmpty { "0" }.toIntOrNull()
        require(limit != null && limit >= 0) { "Enter a retention count greater than 0; use 0 or leave blank for no limit" }
        check(settings.edit().putInt("backupLimit", limit).commit()) { "Could not save the retention limit" }
        state = state.copy(backupLimit = limit, message = if (limit == 0) "The number of backups kept is unlimited." else "Each game keeps at most $limit backups; the oldest backups beyond the limit will be deleted.")
    }
    fun importBackup(uri: Uri) = work {
        require(state.pending.isEmpty()) { "Please restore the unfinished transaction first" }
        val temporary = File(getApplication<Application>().cacheDir, "backup-import-${java.util.UUID.randomUUID()}.zip")
        try {
            val payload = withContext(Dispatchers.IO) {
                getApplication<Application>().contentResolver.openInputStream(uri)?.use { input ->
                    temporary.outputStream().use { output ->
                        val buffer = ByteArray(8192)
                        var total = 0L
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            total += n
                            require(total <= BackupArchive.MAX_TOTAL_BYTES + 1024 * 1024) { "Backup archive is too large" }
                            output.write(buffer, 0, n)
                        }
                    }
                } ?: error("Could not read the selected backup archive")
                BackupArchive.read(temporary).also { BackupArchive.create(archiveDirectory, it) }
            }
            state = state.copy(message = "Backup archive imported (${payload.packageName}). Select the matching game to restore it from the list.")
        } finally { withContext(Dispatchers.IO) { temporary.delete() } }
    }
    fun folder(uri: Uri) {
        runCatching { BackupDestination.remember(getApplication(), uri) }.onSuccess {
            settings.edit().putString("folder", uri.toString()).apply()
            state = state.copy(folder = uri.toString(), message = "Backup folder remembered. You can start backing up.")
        }.onFailure { notice(it.message ?: "Could not save folder access. Please choose the local folder again") }
    }
    fun autoOpen(value: Boolean) { settings.edit().putBoolean("autoOpenFolder", value).apply(); state = state.copy(autoOpenFolder = value) }
    fun freeFolder(uri: Uri) {
        if (state.busy) return
        runCatching { BackupDestination.remember(getApplication(), uri) }.onSuccess {
            settings.edit().putString("freeFolder", uri.toString()).apply()
            state = state.copy(freeFolder = uri.toString(), message = "Free Edit export folder saved.")
        }.onFailure { notice(it.message ?: "Folder access failed") }
    }
    fun freeScan() = work {
        require(state.pending.isEmpty()) { "Please restore the unfinished transaction first" }
        val snapshot = withContext(Dispatchers.IO) { device.freeSnapshot(state.packageName, android.os.Process.myUid() / 100000) }
        val sources = withContext(Dispatchers.Default) { snapshot.files.filter(FreeEditEngine::exportable).map { FreeSource(it.path, FreeEditEngine.detect(it)) } }
        val accounts = withContext(Dispatchers.Default) { FreeEditEngine.accounts(snapshot) }
        state = state.copy(freeSnapshot = snapshot, freeSources = sources,
            freeSelected = sources.filter { it.codec == FreeCodec.PREFS_XML }.map { it.path }.toSet(), freeAccounts = accounts,
            freeAccount = accounts.singleOrNull(), freeReview = null,
            accessStatus = "${device.backend.label}: Free Edit file read verified.",
            message = "Found ${sources.count { it.codec != FreeCodec.PREFS_XML }} .data files and ${sources.count { it.codec == FreeCodec.PREFS_XML }} XML files; XML files are exported with the selected save by default and can also be edited separately.")
    }
    fun freeSelect(path: String, selected: Boolean) {
        if (!state.busy && state.freeSources.any { it.path == path }) state = state.copy(
            freeSelected = if (selected) state.freeSelected + path else state.freeSelected - path, preview = null, previewMode = null, previewDataMode = null)
    }
    fun freeAccount(account: String) {
        if (!state.busy && account in state.freeAccounts) state = state.copy(freeAccount = account)
    }
    fun freeExport() = work {
        require(state.pending.isEmpty()) { "Please restore the unfinished transaction first" }
        val folder = requireNotNull(state.freeFolder) { "Please choose an export folder for Free Edit first" }
        val selected = state.freeSelected.toSet()
        require(selected.isNotEmpty()) { "Please choose .data or XML files first" }
        val exported = withContext(Dispatchers.IO) {
            val snapshot = device.freeSnapshot(state.packageName, android.os.Process.myUid() / 100000)
            val directory = FreeEditDocuments.createDirectory(getApplication(), Uri.parse(folder))
            val exported = FreeEditEngine.create(snapshot, selected, state.freeAccount, directory.toString())
            val documents = FreeEditDocuments.write(getApplication(), directory, exported.second)
            freeStore.save(exported.first)
            check(settings.edit().putString("freeSession", exported.first.id).commit()) { "Could not save the export record" }
            exported.first to documents
        }
        val session = exported.first
        state = state.copy(freeSession = session, freeReview = null, freeOpenRequest = session.directory, freeOpenDirectory = true,
            freeOpenDocuments = exported.second.map(Uri::toString),
            message = "Exported ${session.entries.size} files. Please choose an app to open the folder and edit them, then come back to import.")
    }
    fun freeImport(uris: List<Uri>? = null) = work {
        val session = requireNotNull(state.freeSession) { "Please export the decoded files first" }
        require(session.snapshot.packageName == state.packageName && session.snapshot.user == android.os.Process.myUid() / 100000) { "The export record does not match the current game or Android user" }
        val review = withContext(Dispatchers.IO) {
            val read = if (uris == null) FreeEditDocuments.readDirectory(getApplication(), Uri.parse(session.directory))
                else FreeEditDocuments.readUris(getApplication(), uris)
            FreeEditEngine.match(session, read.documents).let { it.copy(ignored = read.ignored + it.ignored) }
        }
        state = state.copy(freeReview = review, message = "Import comparison complete: ${review.changed} files changed, ${review.unresolved} awaiting a choice, ${review.ignored.size} extra files ignored.")
    }
    fun freeChoose(path: String, id: String?) {
        if (!state.busy) state = state.copy(freeReview = state.freeReview?.select(path, id), preview = null, previewMode = null, previewDataMode = null)
    }
    fun freePreview() = work {
        require(state.mode == AssistantMode.FREE && state.personalUseAccepted) { "Please accept the personal use terms first" }
        require(state.pending.isEmpty()) { "Please restore the unfinished transaction first" }
        val session = requireNotNull(state.freeSession)
        require(session.snapshot.packageName == state.packageName) { "Please switch to the game that matches the export record" }
        withContext(Dispatchers.IO) { device.verifySnapshot(session.snapshot) }
        val plan = withContext(Dispatchers.Default) { FreeEditEngine.plan(session, requireNotNull(state.freeReview) { "Please import the modified files first" }) }
        if (plan.outputs.isEmpty()) state = state.copy(message = "No content changes need to be repackaged and written back.")
        else state = state.copy(preview = plan, previewMode = AssistantMode.FREE)
    }
    fun freeOpenDirectory() = work {
        val session = requireNotNull(state.freeSession)
        val documents = withContext(Dispatchers.IO) { FreeEditDocuments.children(getApplication(), Uri.parse(session.directory)) }
        state = state.copy(freeOpenRequest = session.directory, freeOpenDirectory = true, freeOpenDocuments = documents.map(Uri::toString))
    }
    fun freeOpenFile(entry: FreeEditEntry) = work {
        val session = requireNotNull(state.freeSession)
        require(entry in session.entries)
        val uri = withContext(Dispatchers.IO) { FreeEditDocuments.find(getApplication(), Uri.parse(session.directory), entry.name) }
        state = state.copy(freeOpenRequest = uri.toString(), freeOpenDirectory = false, freeOpenDocuments = emptyList(),
            freeOpenMime = if (entry.codec == FreeCodec.RAW) "application/octet-stream" else "text/plain")
    }
    fun consumedFreeOpen() { state = state.copy(freeOpenRequest = null, freeOpenDocuments = emptyList()) }
    fun canResumeFree() = settings.contains("freeSession")
    fun freeResume() = work {
        val id = requireNotNull(settings.getString("freeSession", null)) { "No export record to resume" }
        val session = withContext(Dispatchers.IO) { freeStore.load(id) }
        require(session.snapshot.packageName == state.packageName) { "The last exported game is ${session.snapshot.packageName}. Please select that game first." }
        state = state.copy(freeSession = session, freeReview = null, message = "Loaded the last export record. You can open the folder or import your changes.")
    }
    fun consumedFolderRequest() { state = state.copy(openFolderRequest = null) }
    fun backupNow() = work {
        require(state.pending.isEmpty()) { "Please restore the unfinished transaction before backing up the current save" }
        state = state.copy(message = "Checking whether the game has exited and backing up the local .data and XML…")
        val info = withContext(Dispatchers.IO) { BackupArchive.create(archiveDirectory, device.backup(state.packageName.trim(), android.os.Process.myUid() / 100000)) }
        refreshBackups()
        val tree = state.folder
        if (tree != null) exportToFolder(info, tree)
        else state = state.copy(message = "${state.backupNames["archive:${info.file.name}"]} saved inside the app; you can choose a folder to export it.")
    }
    fun exportOriginal(id: String) = work {
        val tree = requireNotNull(state.folder) { "Please choose a local backup folder first" }
        val info = withContext(Dispatchers.IO) { BackupArchive.create(File(getApplication<Application>().cacheDir, "backup-exports"), repository.originals(id)) }
        try { exportToFolder(info, tree, state.backupNames["transaction:$id"]) }
        finally { withContext(Dispatchers.IO) { info.file.delete() } }
    }
    fun exportArchive(info: BackupInfo) = work {
        val tree = requireNotNull(state.folder) { "Please choose a local backup folder first" }
        require(info.file.canonicalFile.parentFile == archiveDirectory.canonicalFile)
        exportToFolder(info, tree)
    }
    private suspend fun exportToFolder(info: BackupInfo, tree: String, label: String? = state.backupNames["archive:${info.file.name}"]) {
        val name = "${label ?: info.file.nameWithoutExtension}.zip"
        withContext(Dispatchers.IO) { BackupDestination.write(getApplication(), Uri.parse(tree), info.file, name) }
        state = state.copy(message = "Backup exported and verified: ${info.count} files. $name", openFolderRequest = if (state.autoOpenFolder) tree else null)
    }
}
