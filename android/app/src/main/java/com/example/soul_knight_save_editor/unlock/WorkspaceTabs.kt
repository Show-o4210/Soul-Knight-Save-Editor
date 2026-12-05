package com.example.soul_knight_save_editor.unlock

/** Stable IDs keep navigation and per-tab state independent of tab order and future additions. */
data class WorkspaceTab(val id: String, val label: String)
object WorkspaceTabs {
    val saves = WorkspaceTab("saves", "Saves")
    val characters = WorkspaceTab("characters", "Heroes")
    val items = WorkspaceTab("items", "Items")
    val weapons = WorkspaceTab("weapons", "Weapons")
    val free = WorkspaceTab("free", "Free Edit")
}

fun AssistantState.selectTab(tab: WorkspaceTab): AssistantState = copy(
    page = AssistantPage.WORKSPACE, workspaceTab = tab.id, preview = null, previewMode = null, previewDataMode = null
)

fun AssistantState.selectPackage(value: String): AssistantState = copy(
    packageName = value, pinnedTarget = null, snapshot = null, catalog = null, petStates = emptyList(), petMessage = "Scan pet saves first", accounts = emptyList(), dataMode = null,
    relockInventory = null, relockMessage = "Load a save first to check what can be relocked",
    freeSnapshot = null, freeSources = emptyList(), freeSelected = emptySet(), freeAccounts = emptyList(), freeAccount = null,
    freeSession = null, freeReview = null, freeOpenRequest = null,
    progression = emptyList(), weaponStates = emptyList(), expertItems = ItemChoices(), expertWeapons = WeaponChoices(), choices = ModeChoices(), itemChoices = ItemChoices(), itemRoot = null,
    weaponInfo = null, weaponMessage = "Scan weapon saves first",
    weaponSkinInventory = null, weaponSkinMessage = "Load weapon skin saves first",
    quickWeaponSkins = WeaponSkinSelection(), expertWeaponSkins = WeaponSkinSelection(),
    weaponEvolutionInventory = null, weaponEvolutionMessage = "Load weapon evolution saves first",
    quickWeaponEvolution = WeaponEvolutionSelection(), expertWeaponEvolution = WeaponEvolutionSelection(),
    mythicInventory = null, mythicMessage = "Load mythic weapon saves first",
    quickMythic = MythicSelection(), expertMythic = MythicSelection(),
    preview = null, previewMode = null, previewDataMode = null, itemMessage = "Scan item saves first",
    page = AssistantPage.WORKSPACE, workspaceTab = WorkspaceTabs.saves.id,
    message = "Target switched. Scan this version's local saves."
)

/** Discard stale content while retaining a session location unless the target version changes. */
fun AssistantState.clearLoaded(message: String, clearTarget: Boolean = false): AssistantState = copy(
    snapshot = null, pinnedTarget = if (clearTarget) null else pinnedTarget, catalog = null, accounts = emptyList(), dataMode = null,
    relockInventory = null, relockMessage = "Load a save first to check what can be relocked",
    freeSnapshot = null, freeSources = emptyList(), freeSelected = emptySet(), freeAccounts = emptyList(), freeAccount = null, freeReview = null,
    progression = emptyList(), weaponStates = emptyList(), petStates = emptyList(), choices = ModeChoices(),
    itemRoot = null, itemChoices = ItemChoices(), expertItems = ItemChoices(), expertWeapons = WeaponChoices(),
    weaponSkinInventory = null, weaponSkinMessage = "Load weapon skin saves first",
    quickWeaponSkins = WeaponSkinSelection(), expertWeaponSkins = WeaponSkinSelection(),
    weaponEvolutionInventory = null, weaponEvolutionMessage = "Load weapon evolution saves first",
    quickWeaponEvolution = WeaponEvolutionSelection(), expertWeaponEvolution = WeaponEvolutionSelection(),
    mythicInventory = null, mythicMessage = "Load mythic weapon saves first",
    quickMythic = MythicSelection(), expertMythic = MythicSelection(),
    weaponInfo = null, preview = null, previewMode = null, previewDataMode = null, message = message,
    itemMessage = "Load a save first", weaponMessage = "Load a save first", petMessage = "Load a save first"
)

fun AssistantState.afterStorageFailure(error: Exception): AssistantState {
    val invalidates = generateSequence<Throwable>(error) { it.cause }.any {
        it is SaveSnapshotChanged || it is AccessFailure && it.kind in setOf(
            AccessFailureKind.GAME_RUNNING, AccessFailureKind.PROCESS_CHECK_FAILED,
            AccessFailureKind.SOURCE_CHANGED, AccessFailureKind.TIMEOUT, AccessFailureKind.SESSION_DISCONNECTED)
    }
    val text = error.message ?: "Operation not completed; saved backups are still kept"
    return if (invalidates) clearLoaded(text) else copy(message = text, preview = null, previewMode = null, previewDataMode = null)
}
