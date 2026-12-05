package com.example.soul_knight_save_editor.unlock

import android.app.Activity
import android.net.Uri
import android.os.SystemClock
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.example.soul_knight_save_editor.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val quickColors = lightColorScheme(primary = Color(0xFF66509C), onPrimary = Color.White,
    background = Color(0xFFF5EFFC), surface = Color(0xFFFFFBFF), surfaceVariant = Color(0xFFECE3F6),
    onSurface = Color(0xFF2C223B), onSurfaceVariant = Color(0xFF655A75), outlineVariant = Color(0xFFD7CCE6))
private val expertColors = darkColorScheme(primary = Color(0xFFD5BFFF), onPrimary = Color(0xFF302047),
    background = Color(0xFF1D1330), surface = Color(0xFF2B2041), surfaceVariant = Color(0xFF3C2E56),
    onSurface = Color(0xFFF6EEFF), onSurfaceVariant = Color(0xFFCEBEDF), outlineVariant = Color(0xFF65527E))
private val freeColors = darkColorScheme(primary = Color(0xFFE7E7EB), onPrimary = Color(0xFF151517),
    primaryContainer = Color(0xFF333338), onPrimaryContainer = Color(0xFFF1F1F4),
    secondary = Color(0xFFC6C6CE), onSecondary = Color(0xFF202024),
    secondaryContainer = Color(0xFF2B2B30), onSecondaryContainer = Color(0xFFE9E9ED),
    tertiary = Color(0xFFD6D6DE), onTertiary = Color(0xFF1F1F22),
    tertiaryContainer = Color(0xFF36363B), onTertiaryContainer = Color(0xFFEAEAF0),
    background = Color(0xFF09090B), onBackground = Color(0xFFF5F5F7),
    surface = Color(0xFF18181C), surfaceVariant = Color(0xFF25252A),
    surfaceDim = Color(0xFF111113), surfaceBright = Color(0xFF39393E),
    surfaceContainerLowest = Color(0xFF0B0B0D), surfaceContainerLow = Color(0xFF18181C),
    surfaceContainer = Color(0xFF1E1E22), surfaceContainerHigh = Color(0xFF28282D),
    surfaceContainerHighest = Color(0xFF333338),
    onSurface = Color(0xFFF5F5F7), onSurfaceVariant = Color(0xFFB9B9C3),
    outline = Color(0xFF777780), outlineVariant = Color(0xFF42424B), surfaceTint = Color(0xFFE7E7EB))
private val guideColors = darkColorScheme(primary = Color(0xFFE1D0FB), onPrimary = Color(0xFF38264F),
    background = Color(0xFF675A7B), surface = Color(0xFF423550),
    onSurface = Color(0xFFFFF8FF), onSurfaceVariant = Color(0xFFE8DBF3), outlineVariant = Color(0xFFA995BF))
private val names = mapOf("Knight" to "Knight", "Ranger" to "Ranger", "Mage" to "Mage", "Assassin" to "Assassin",
    "Alchemist" to "Alchemist", "Engineer" to "Engineer", "Vampire" to "Vampire", "Paladin" to "Paladin",
    "Priest" to "Priest", "Robot" to "Robot", "LadyChef" to "Chef")
internal fun Hero.label() = "${names[name] ?: name} · c$index"
private fun accountLabel(value: String) = if (value.isEmpty()) "Local account" else "Account …${value.takeLast(4)}"
private fun timestamp(value: Long) = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(value))

@Composable fun AssistantApp(model: AssistantModel, chooseFolder: () -> Unit, openFolder: () -> Unit, importBackup: () -> Unit = {},
    chooseFreeFolder: () -> Unit = {}, importFreeFiles: () -> Unit = {}) {
    val state = model.state
    val view = LocalView.current
    var headerCompact by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val cheerTrigger = remember(model) { CheerTrigger(model.hasDiscoveredCheer()) }
    var cheerFirst by remember { mutableStateOf<Boolean?>(null) }
    var cheerToast by remember { mutableStateOf<Toast?>(null) }
    DisposableEffect(Unit) { onDispose { cheerToast?.cancel() } }
    val titleClick = {
        headerCompact = false
        if (!state.busy) {
            val event = cheerTrigger.tap(SystemClock.elapsedRealtime())
            if (event.triggered) {
                cheerToast?.cancel()
                if (event.firstDiscovery) model.markCheerDiscovered()
                cheerFirst = event.firstDiscovery
            } else event.hint?.let { hint ->
                cheerToast?.cancel()
                cheerToast = Toast.makeText(context, hint, Toast.LENGTH_SHORT).also { it.show() }
            }
        }
    }
    LaunchedEffect(state.mode, state.page, state.workspaceTab) { headerCompact = false }
    val headerScroll = remember(state.mode, state.page, state.workspaceTab) {
        object : NestedScrollConnection {
            var distance = 0f
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && consumed.y != 0f) {
                    if (distance * consumed.y < 0) distance = 0f
                    distance += consumed.y
                    if (distance < -24f) headerCompact = true
                    if (distance > 24f) headerCompact = false
                }
                return Offset.Zero
            }
        }
    }
    SideEffect { (view.context as? Activity)?.window?.let { WindowCompat.getInsetsController(it, view).isAppearanceLightStatusBars = state.mode == AssistantMode.QUICK } }
    BackHandler(state.mode != null && state.preview == null && state.applyOutcome == null) {
        if (state.busy) model.notice("Operation in progress. Please wait.")
        else model.back()
    }
    AnimatedContent(targetState = state.mode to state.page, label = "mode-transition", transitionSpec = {
        if (initialState.first != targetState.first)
            (fadeIn(tween(240)) + scaleIn(tween(340), initialScale = .95f) + slideInVertically(tween(340)) { it / 14 }) togetherWith
                (fadeOut(tween(150)) + scaleOut(tween(220), targetScale = 1.03f) + slideOutVertically(tween(220)) { -it / 18 })
        else (fadeIn(tween(180)) + slideInHorizontally(tween(240)) { it / 16 }) togetherWith
            (fadeOut(tween(120)) + slideOutHorizontally(tween(180)) { -it / 16 })
    }) { (mode, page) ->
        val palette = when (mode) { null -> guideColors; AssistantMode.QUICK -> quickColors; AssistantMode.EXPERT -> expertColors; AssistantMode.FREE -> freeColors }
        MaterialTheme(colorScheme = palette) {
            Box(Modifier.fillMaxSize()) {
                ArchiveBackdrop(mode, Modifier.matchParentSize())
                Column(Modifier.align(Alignment.TopCenter).widthIn(max = 720.dp).fillMaxSize().safeDrawingPadding().padding(horizontal = 18.dp).nestedScroll(headerScroll)) {
                    AnimatedHeader(mode, page, state.busy, headerCompact, titleClick, model::guide,
                        { model.page(AssistantPage.SETTINGS) }, model::back)
                    if (mode != null && mode != AssistantMode.FREE && page == AssistantPage.WORKSPACE &&
                        state.workspaceTab != WorkspaceTabs.saves.id && state.snapshot != null) {
                        Text(state.dataMode?.let { "Editing: ${it.label} ${it.extension}" } ?: "Choose a format on the Saves page first",
                            style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(bottom = 6.dp))
                    }
                    if (mode == null) Guide(model, Modifier.weight(1f))
                    else when (page) {
                        AssistantPage.WORKSPACE -> if (mode == AssistantMode.FREE && state.workspaceTab != WorkspaceTabs.saves.id)
                            FreeEditPage(model, chooseFreeFolder, importFreeFiles, Modifier.weight(1f))
                            else WorkspaceContent(model, mode, Modifier.weight(1f))
                        AssistantPage.BACKUPS -> Backups(model, chooseFolder, openFolder, importBackup, Modifier.weight(1f))
                        AssistantPage.SETTINGS -> Settings(model, Modifier.weight(1f))
                    }
                    if (mode != null && page == AssistantPage.WORKSPACE) MainTabs(state, model)
                }
            }
        }
    }
    MaterialTheme(colorScheme = when (state.mode) { null -> guideColors; AssistantMode.QUICK -> quickColors; AssistantMode.EXPERT -> expertColors; AssistantMode.FREE -> freeColors }) {
        Preview(model)
        state.applyOutcome?.let { ApplyOutcomeDialog(it, model::dismissApplyOutcome) }
        cheerFirst?.let { first -> ShowcheerEgg(first) { cheerFirst = null } }
        if (state.consentPromptVisible) AlertDialog(onDismissRequest = model::declinePersonalUse,
            title = { Text("Personal save use confirmation") },
            text = { Text("This tool should only be used on local saves on a personal phone or virtual machine that you have permission to access. Review the preview and keep a backup before making changes; you are responsible for the changes and their consequences. You can use write functions only after confirming.") },
            confirmButton = { Button(model::acceptPersonalUse) { Text("I understand and agree") } },
            dismissButton = { TextButton(model::declinePersonalUse) { Text("Skip writing for now") } })
    }
}

/** Add future features here: stable tab ID, label and renderer. Navigation has no fixed tab count. */
private data class WorkspaceSection(val tab: WorkspaceTab, val render: @Composable (AssistantModel, AssistantMode, Modifier) -> Unit)
private val workspaceSections = listOf(
    WorkspaceSection(WorkspaceTabs.saves) { model, _, modifier -> SavesPage(model, modifier) },
    WorkspaceSection(WorkspaceTabs.characters) { model, mode, modifier -> CharactersPage(model, mode, modifier) },
    WorkspaceSection(WorkspaceTabs.items) { model, mode, modifier -> ItemsPage(model, mode, modifier) },
    WorkspaceSection(WorkspaceTabs.weapons) { model, mode, modifier -> WeaponsPage(model, mode, modifier) }
)

@Composable private fun WorkspaceContent(model: AssistantModel, mode: AssistantMode, modifier: Modifier) {
    val holder = rememberSaveableStateHolder()
    val section = workspaceSections.firstOrNull { it.tab.id == model.state.workspaceTab } ?: workspaceSections.first()
    holder.SaveableStateProvider(section.tab.id) { section.render(model, mode, modifier) }
}

@Composable private fun MainTabs(state: AssistantState, model: AssistantModel) {
    WorkspaceTabBar(state, if (state.mode == AssistantMode.FREE) listOf(WorkspaceTabs.saves, WorkspaceTabs.free) else workspaceSections.map { it.tab }, model::tab)
}

@Composable private fun Guide(model: AssistantModel, modifier: Modifier) {
    val state = model.state
    Column(modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ModeCard("Quick Mode", "Quick edits for heroes, items, and weapons", "Select heroes, items, or weapon obtain counts; preview before applying.", AssistantMode.QUICK,
            Modifier.height(204.dp).fillMaxWidth()) { model.chooseMode(AssistantMode.QUICK) }
        ModeCard("Expert Mode", "Pick heroes, items, and weapons one by one", "Choose entries and parameters, then preview before writing them all back.", AssistantMode.EXPERT,
            Modifier.height(204.dp).fillMaxWidth()) { model.chooseMode(AssistantMode.EXPERT) }
        ModeCard("Free Edit", "Export decoded files · edit in an external app · import and repackage", "Edit file contents yourself; no text editor is built in.", AssistantMode.FREE,
            Modifier.height(204.dp).fillMaxWidth()) { model.chooseMode(AssistantMode.FREE) }
        Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface.copy(alpha = .78f),
            contentColor = MaterialTheme.colorScheme.onSurface) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 4.dp)) {
                CheckLine("Remember my choice and skip this next time", state.rememberMode, true, model::rememberMode)
                Text("The same safety checks · only your own local saves", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
            }
        }
    }
}

@Composable private fun ModeCard(title: String, caption: String, description: String, mode: AssistantMode, modifier: Modifier,
    onClick: () -> Unit) {
    val dark = mode != AssistantMode.QUICK
    val free = mode == AssistantMode.FREE
    Card(onClick, shape = RoundedCornerShape(24.dp), modifier = modifier.testTag("choose-${mode.name.lowercase()}")) {
        Box(Modifier.fillMaxSize()) {
            if (free) {
                Box(Modifier.matchParentSize().background(Brush.horizontalGradient(listOf(Color(0xFF101012), Color(0xFF222226)))))
                FreeCardArtwork(Modifier.matchParentSize())
            } else {
                Image(painterResource(if (dark) R.drawable.background_expert else R.drawable.background_quick), null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
                Box(Modifier.matchParentSize().background((if (dark) Color(0xFF25153F) else Color(0xFFF8F1FF)).copy(alpha = .77f)))
            }
            Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.SpaceBetween) {
                Text(caption, style = MaterialTheme.typography.labelMedium, color = if (free) Color(0xFFB9B9C3) else if (dark) Color(0xFFD8C5EF) else Color(0xFF6A4F94))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold,
                        color = if (dark) Color.White else Color(0xFF332346))
                    Text(description, color = if (free) Color(0xFFD6D6DE) else if (dark) Color(0xFFE3D5F2) else Color(0xFF5A486F), style = MaterialTheme.typography.bodyMedium)
                }
                Text("Tap to enter  →", color = if (dark) Color.White else Color(0xFF513973), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable private fun CharactersPage(model: AssistantModel, renderMode: AssistantMode, modifier: Modifier) {
    val state = model.state
    if (state.choices.relocking(renderMode)) {
        RelockCharacterContent(state, renderMode, modifier, model::characterRelock,
            { roles, skins, skills -> model.quick(roles = roles, skins = skins, skills = skills) }, model::select,
            model::preview, { model.tab(WorkspaceTabs.saves) }, { model.page(AssistantPage.BACKUPS) }, model::requestConsent)
        return
    }
    val catalog = state.catalog
    val quick = renderMode == AssistantMode.QUICK
    var query by rememberSaveable { mutableStateOf("") }
    var selectedOnly by rememberSaveable { mutableStateOf(false) }
    Column(modifier) {
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 14.dp)) {
            item { Panel(title = "Heroes", help = HelpTopics.roles) {
                catalog?.let { Text(accountLabel(it.account), style = MaterialTheme.typography.labelSmall) }
                CharacterActionSelector(false, !state.busy, model::characterRelock)
                if (catalog == null) {
                    Text("Load a save first.")
                    OutlinedButton({ model.tab(WorkspaceTabs.saves) }, enabled = !state.busy) { Text("Go to saves") }
                }
            } }
            if (catalog != null && quick && catalog.heroes.isNotEmpty()) item { Panel(title = "Heroes and skills", help = HelpTopics.roles) {
                CheckLine("Unlock all heroes", state.choices.quickRoles, !state.busy) { model.quick(roles = it) }
                CheckLine("Unlock all skins", state.choices.quickSkins, !state.busy) { model.quick(skins = it) }
                CheckLine("Raise heroes to at least level 7", state.choices.quickLevels, !state.busy && !catalog.xmlOnly && state.progression.isNotEmpty() && state.progression.all { it.level != null }) { model.quick(levels = it) }
                CheckLine("Unlock existing skill entries", state.choices.quickSkills, !state.busy && !catalog.xmlOnly && state.progression.isNotEmpty() && state.progression.all { it.skillError == null }) { model.quick(skills = it) }
                if (catalog.xmlOnly) Text("Levels and skills are unavailable for now", style = MaterialTheme.typography.labelSmall)
                if (!state.personalUseAccepted) TextButton(model::requestConsent) { Text("Confirm personal use first") }
            } }
            if (catalog != null && quick) item { Panel(title = "Pets", help = HelpTopics.pets) {
                Text(state.petMessage, style = MaterialTheme.typography.bodySmall)
                CheckLine("Unlock existing pets (${state.petStates.size})", state.choices.quickPets,
                    !state.busy && state.petStates.isNotEmpty()) { model.quick(pets = it) }
            } }
            item { Status(state) }
            if (state.pending.isNotEmpty()) item { Panel {
                Text("An unfinished write-back exists. Restore it first", fontWeight = FontWeight.Bold)
                Button({ model.page(AssistantPage.BACKUPS) }, enabled = !state.busy) { Text("Go to Backup & Restore") }
            } }
            if (catalog != null && !quick) {
                item { Panel(title = "Select heroes", help = HelpTopics.roles) {
                    OutlinedTextField(query, { query = it }, label = { Text("Hero name or ID") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    CheckLine("Show selected heroes only", selectedOnly, true) { selectedOnly = it }
                } }
                val selected = state.choices.expert
                val heroes = catalog.heroes.filter { (it.label().contains(query, true) || it.name.contains(query, true)) &&
                    (!selectedOnly || it.index in selected.heroes || it.index in selected.levelHeroes || selected.skins.any { skin -> skin.hero == it.index } || selected.skillIds.any { skill -> skill.hero == it.index }) }
                if (heroes.isEmpty()) item { Panel { Text("No matching entries. Try the hero's internal name or ID.") } }
                item { Panel(title = "Bulk select", help = HelpTopics.roles) {
                    val selected = state.choices.expert
                    Text("Heroes ${selected.heroes.size} · skins ${selected.skins.size} · levels ${selected.levelHeroes.size} · skills ${selected.skillIds.size} · pets ${selected.petIds.size} pending changes")
                    TextButton({ model.select(selected.copy(heroes = selected.heroes + heroes.filter { it.unlocked == false }.map { it.index },
                        skins = selected.skins + heroes.flatMap { hero -> hero.skins.filterValues { it != 1 }.keys.map { SkinId(hero.index, it) } })) }, enabled = !state.busy) { Text("Select locked heroes and skins from search results") }
                    TextButton({ model.select(UnlockSelection()) }, enabled = !state.busy) { Text("Clear all selections on the Heroes page") }
                    TextButton({ model.select(selected.copy(levelHeroes = selected.levelHeroes + state.progression.filter { it.level != null && heroes.any { hero -> hero.index == it.hero } }.map { it.hero })) }, enabled = !state.busy) { Text("Select available levels from results") }
                    TextButton({ model.select(selected.copy(skillIds = selected.skillIds + state.progression.filter { heroes.any { hero -> hero.index == it.hero } }.flatMap { progress -> progress.skills.filterValues { !it }.keys.map { SkillId(progress.hero, it) } })) }, enabled = !state.busy) { Text("Select locked skills from results") }
                } }
                items(heroes, key = { "hero-${it.index}" }) { hero -> HeroCard(hero, state, model) }
                item { Panel(title = "Pets · ${state.choices.expert.petIds.size} to unlock", help = HelpTopics.pets) {
                    Text(state.petMessage)
                    TextButton({ model.select(state.choices.expert.copy(petIds = state.choices.expert.petIds + state.petStates.filter { !it.unlocked && (it.definition.label.contains(query, true) || it.definition.id.contains(query, true)) }.map { it.definition.id })) }, enabled = !state.busy) { Text("Select locked pets from search results") }
                } }
                items(state.petStates.filter { (it.definition.label.contains(query, true) || it.definition.id.contains(query, true)) && (!selectedOnly || it.definition.id in selected.petIds) }, key = { "pet-${it.definition.id}" }) { pet -> Panel(title = pet.definition.label, help = HelpTopic(pet.definition.label, "${HelpTopics.pets.text}\n\nPet ID: ${pet.definition.id}")) {
                    CheckLine(if (pet.unlocked) "Unlocked" else "Unlock this pet", pet.unlocked || pet.definition.id in state.choices.expert.petIds,
                        !state.busy && !pet.unlocked) { checked ->
                        val selection = state.choices.expert
                        model.select(selection.copy(petIds = if (checked) selection.petIds + pet.definition.id else selection.petIds - pet.definition.id))
                    }
                } }

            }
        }
        PendingEdits(state, renderMode, model::preview)
    }
}

@Composable internal fun PendingEdits(state: AssistantState, renderMode: AssistantMode, onPreview: () -> Unit) {
    val catalog = state.catalog ?: return
    val quick = renderMode == AssistantMode.QUICK
    val characters = EditEngine.hasCharacters(state.choices.selection(renderMode, catalog, state.relockInventory))
    val items = state.itemsFor(renderMode).hasChanges
    val weapons = (if (quick) state.choices.quickWeapons else state.expertWeapons.hasChanges) || state.weaponSkinsFor(renderMode).hasChanges ||
        state.weaponEvolutionFor(renderMode).hasChanges || state.mythicFor(renderMode).hasChanges
    Text("Pending changes across pages: heroes ${if (characters) "selected" else "not selected"} · items ${if (items) "selected" else "not selected"} · weapons ${if (weapons) "selected" else "not selected"}",
        style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(vertical = 6.dp))
    Button(onPreview, enabled = !state.busy && state.pending.isEmpty() && state.personalUseAccepted && state.mode == renderMode &&
        (characters || items || weapons) && state.itemsFor(renderMode).valid && (quick || state.expertWeapons.valid),
        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp).heightIn(min = 52.dp).testTag("preview-all-edits")) {
        Text("Preview all pending changes")
    }
}

@Composable private fun HeroCard(hero: Hero, state: AssistantState, model: AssistantModel) {
    var expanded by rememberSaveable(hero.index) { mutableStateOf(false) }
    val selection = state.choices.expert
    Panel(title = hero.label(), help = HelpTopics.roles) {
        Text("${hero.skins.count { it.value == 1 }}/${hero.skins.size} skins unlocked", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (hero.unlocked != null) CheckLine(if (hero.unlocked) "Hero unlocked" else "Unlock hero", hero.unlocked || hero.index in selection.heroes, !state.busy && !hero.unlocked) {
            model.select(selection.copy(heroes = if (it) selection.heroes + hero.index else selection.heroes - hero.index))
        }
        val progress = state.progression.firstOrNull { it.hero == hero.index }
        CheckLine("Level at least 7 · current ${progress?.level ?: "unavailable"}", hero.index in selection.levelHeroes,
            !state.busy && progress?.level != null) {
            model.select(selection.copy(levelHeroes = if (it) selection.levelHeroes + hero.index else selection.levelHeroes - hero.index))
        }
        progress?.levelError?.let { Text(it, style = MaterialTheme.typography.labelSmall) }
        progress?.skillError?.let { Text(it, style = MaterialTheme.typography.labelSmall) }
        progress?.skills?.forEach { (id, unlocked) ->
            val skill = SkillId(hero.index, id)
            CheckLine("Skill #$id${if (unlocked) " · Unlocked" else ""}", unlocked || skill in selection.skillIds, !state.busy && !unlocked) {
                model.select(selection.copy(skillIds = if (it) selection.skillIds + skill else selection.skillIds - skill))
            }
        }
        Row {
            TextButton({ model.select(selection.copy(skins = selection.skins + hero.skins.filterValues { it != 1 }.keys.map { SkinId(hero.index, it) })) }, enabled = !state.busy) { Text("Select locked skins") }
            TextButton({ expanded = !expanded }) { Text(if (expanded) "Collapse" else "Expand") }
        }
        if (expanded) hero.skins.toSortedMap().forEach { (id, value) ->
            val skin = SkinId(hero.index, id)
            CheckLine("Skin #$id · ${if (value == 1) "unlocked" else "original value $value"}", value == 1 || skin in selection.skins, !state.busy && value != 1) {
                model.select(selection.copy(skins = if (it) selection.skins + skin else selection.skins - skin))
            }
        }
    }
}

@Composable private fun Backups(model: AssistantModel, chooseFolder: () -> Unit, openFolder: () -> Unit, importBackup: () -> Unit, modifier: Modifier) {
    val state = model.state
    var restoreId by remember { mutableStateOf<String?>(null) }
    var restoreMode by remember(state.dataMode) { mutableStateOf(state.dataMode ?: SaveDataMode.LEGACY) }
    var renameId by remember { mutableStateOf<String?>(null) }
    var renameText by remember { mutableStateOf("") }
    LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
        item { Panel {
            Text("Backup & restore", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text("Keep your originals safe", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Current version: ${state.packageName}", style = MaterialTheme.typography.labelSmall)
            Text("The current save backup includes the local .data, .data.new, native temporary recovery shards, and any XML found. Backups contain personal save data—do not share them publicly.", style = MaterialTheme.typography.bodySmall)
        } }
        item { Panel(title = "Backup folder", help = HelpTopics.backups) {
            Text(state.folder?.let { BackupDestination.label(Uri.parse(it)) } ?: "Not selected yet. We recommend creating a dedicated folder in Documents.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(chooseFolder, enabled = !state.busy, modifier = Modifier.weight(1f)) { Text(if (state.folder == null) "Choose folder" else "Change folder") }
                OutlinedButton(openFolder, enabled = !state.busy && state.folder != null, modifier = Modifier.weight(1f)) { Text("Open folder") }
            }
            CheckLine("Open folder automatically after export", state.autoOpenFolder, !state.busy, model::autoOpen)
            Button(model::backupNow, enabled = !state.busy && state.pending.isEmpty(), modifier = Modifier.fillMaxWidth()) { Text("Back up current local save") }
            OutlinedButton(importBackup, enabled = !state.busy && state.pending.isEmpty(), modifier = Modifier.fillMaxWidth()) { Text("Import backup ZIP") }
            Text(if (state.backupLimit == 0) "In-app backups are unlimited. You can change the retention limit in Settings." else "Keep up to ${state.backupLimit} backups per game; the oldest is deleted when the limit is exceeded.", style = MaterialTheme.typography.bodySmall)
        } }
        item { Status(state) }
        items(state.pending, key = { "pending-$it" }) { id -> Panel {
            Text("Unfinished write-back", fontWeight = FontWeight.Bold)
            Text(state.pendingPackages[id] ?: "Target pending verification", style = MaterialTheme.typography.labelSmall)
            Text(timestamp(id.substringBefore('-').toLongOrNull() ?: 0))
            Button({ model.restore(id, true) }, enabled = !state.busy) { Text("Recover unfinished transaction") }
        } }
        val records = state.backupRecords.filter { it.packageName == state.packageName }
        if (records.isNotEmpty()) item { Section("Backups for the current game", "Local snapshots and pre-change originals are ordered by time. External exported copies are not auto-cleaned.") }
        items(records, key = { it.key }) { record -> Panel {
            Text(state.backupNames[record.key].orEmpty(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text("${timestamp(record.createdAt)} · ${record.count} files · ${if (record.kind == "local-save") "local save snapshot" else "original before change"}", color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (record.kind == "pre-change") Text("Restores only the files in the backup, not all game data.", style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton({ renameId = record.key; renameText = state.backupNames[record.key].orEmpty() }, enabled = !state.busy) { Text("Rename") }
                TextButton({
                    if (record.key.startsWith("transaction:")) model.exportOriginal(record.key.removePrefix("transaction:"))
                    else state.archives.singleOrNull { "archive:${it.file.name}" == record.key }?.let(model::exportArchive)
                }, enabled = !state.busy && state.folder != null) { Text("Export") }
                TextButton({ restoreId = record.key }, enabled = !state.busy && state.pending.isEmpty()) { Text("Restore save") }
            }
        } }

    }
    restoreId?.let { id -> AlertDialog(onDismissRequest = { restoreId = null }, title = { Text("Restore ${state.backupNames[id].orEmpty()}?") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Target game: ${state.packageName}")
            Text("Read switch handling during restore:")
            SaveDataModePicker(restoreMode, !state.busy) { restoreMode = it }
            Text(if (restoreMode == SaveDataMode.MODERN) "Restore read switches from the original values in the backup instead of forcing them to 0; if the backup has no XML, keep the current switches."
                else "Existing read switches for the matching account are set to 0; missing keys are not added.")
            Text("Save and fully quit the game first. After the check passes, copy all files from the backup back to their original locations. Later local progress will be overwritten; the current files are backed up automatically before restoring. If the game starts midway, the operation stops and keeps a recovery record. Files outside the backup are not deleted.")
        } },
        confirmButton = { Button({ restoreId = null; model.restoreBackup(id, restoreMode) }, enabled = !state.busy) { Text("Confirm restore") } }, dismissButton = { TextButton({ restoreId = null }) { Text("Cancel") } }) }
    renameId?.let { id -> AlertDialog(onDismissRequest = { renameId = null }, title = { Text("Rename backup") },
        text = { OutlinedTextField(renameText, { renameText = it }, label = { Text("Backup name") }, singleLine = true) },
        confirmButton = { Button({ renameId = null; model.renameBackup(id, renameText) }, enabled = renameText.isNotBlank()) { Text("Save") } },
        dismissButton = { TextButton({ renameId = null }) { Text("Cancel") } }) }
}

@Composable private fun Settings(model: AssistantModel, modifier: Modifier) {
    val state = model.state
    val context = LocalContext.current
    var showDiagnostic by remember { mutableStateOf(false) }
    var backupLimit by remember(state.backupLimit) { mutableStateOf(if (state.backupLimit == 0) "" else state.backupLimit.toString()) }
    LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
        item { Panel {
            Text("General settings", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text("Current game: ${state.packageName}", style = MaterialTheme.typography.bodySmall)
            OutlinedButton({ model.tab(WorkspaceTabs.saves) }, enabled = !state.busy) { Text("Choose a game and scan saves") }
            Button({ model.page(AssistantPage.BACKUPS) }, enabled = !state.busy, modifier = Modifier.fillMaxWidth().testTag("settings-backups")) { Text("Backup & restore${if (state.pending.isNotEmpty()) " · pending restore" else ""}") }
        } }
        item { Panel("Backup retention") {
            Text("Unlimited by default. The limit is counted per game and includes local snapshots plus pre-change originals; when you save, the oldest backups over the limit are deleted immediately. Unfinished transactions and external exported copies are not cleaned up.", style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(backupLimit, { backupLimit = it }, label = { Text("Retention limit (leave blank or 0 for unlimited)") },
                singleLine = true, enabled = !state.busy, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
            OutlinedButton({ model.backupLimit(backupLimit) }, enabled = !state.busy) { Text("Save retention limit") }
        } }
        item { Panel("Save access method") {
            AccessBackend.entries.forEach { backend ->
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = state.accessBackend == backend,
                        onClick = { model.accessBackend(backend) }, enabled = !state.busy && state.pending.isEmpty(),
                        modifier = Modifier.testTag("access-${backend.id}"))
                    Text(if (backend == AccessBackend.NATIVE_ROOT) "Native Root (default)" else "Shizuku Root (alternative)")
                }
            }
            Text("Shizuku Root requires installing Shizuku separately and launching it through Root.", style = MaterialTheme.typography.bodySmall)
            Text(state.accessStatus, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("access-status"))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ model.checkAccess() }, enabled = !state.busy) { Text("Check / retry") }
                if (state.accessBackend == AccessBackend.SHIZUKU_ROOT) {
                    OutlinedButton({ model.checkAccess(requestPermission = true) }, enabled = !state.busy) { Text("Grant Shizuku access") }
                }
            }
            if (state.pending.isNotEmpty()) Text("There is an unfinished transaction. Restore it using the original access method first.", style = MaterialTheme.typography.bodySmall)
            if (state.accessDiagnostic.isNotEmpty()) {
                TextButton({ showDiagnostic = !showDiagnostic }) { Text(if (showDiagnostic) "Hide local diagnostics" else "View local diagnostics") }
                if (showDiagnostic) {
                    Text(state.accessDiagnostic, style = MaterialTheme.typography.bodySmall)
                    TextButton({
                        val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Save access diagnostics", state.accessDiagnostic))
                        model.notice("Local diagnostics copied.")
                    }) { Text("Copy diagnostics") }
                }
            }
        } }
        item { Panel {
            Text("Startup and modes", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            CheckLine("Remember the last mode used", state.rememberMode, !state.busy, model::rememberMode)
            OutlinedButton(model::guide, enabled = !state.busy) { Text("Show the intro guide again") }
        } }
        item { Panel {
            Text("Shared boundaries", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text("All modes share backups and write-back verification. Quick Mode edits by category, Expert Mode selects item by item, and Free Edit modifies files through an external app; Free Edit does not check business-field relationships. Old and new formats are written back in their original encoding.")
            if (!state.personalUseAccepted) OutlinedButton(model::requestConsent) { Text("Confirm personal use terms") }
            Text("Runs locally with no network access", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } }
    }
}

@Composable private fun Preview(model: AssistantModel) {
    val state = model.state
    var expanded by remember(state.preview) { mutableStateOf(false) }
    val readingNote = if (state.previewMode == AssistantMode.FREE) {
        if (state.freeSession?.keepReadingModes == true) "Keep read mode; switches explicitly changed in the imported XML are written back with the changed values."
        else "For legacy-format sources only: existing read switches for the matching account are set to 0; missing keys are not added."
    } else if (state.previewDataMode == SaveDataMode.MODERN) "Keep the original values of the OpenRijTest and OpenNewtonJsonTest read keys; missing keys are not added."
        else "Existing read switches for the matching account are set to 0; missing keys are not added."
    state.preview?.let { patch -> AlertDialog(onDismissRequest = model::dismiss, title = { FeatureTitle("Confirm changes", HelpTopic("Change details", "Target version: ${state.snapshot?.packageName}\n\nSave and fully quit the game first. Before applying, the app checks the game process, verifies the originals, creates a backup, and writes; if the game starts midway, it stops and keeps a recovery record. $readingNote Switching formats clears pending changes and the old preview.")) }, text = {
        LazyColumn(Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Text("${state.previewMode?.label.orEmpty()}\nWill modify ${patch.outputs.size} save files. A backup is created automatically before changes.") }
            if (state.previewMode != AssistantMode.FREE) item {
                Text("Format: ${state.previewDataMode?.extension.orEmpty()}\n$readingNote")
            }
            if (state.previewMode == AssistantMode.FREE) item { Text("Checks format and encoding only; it does not fix field, mirror, or shard relationships. Whether the game can load your modified content is up to you to determine.") }
            items(patch.sections.entries.toList()) { (name, entries) -> Text("$name: ${entries.size} changes", fontWeight = FontWeight.Bold) }
            item { TextButton({ expanded = !expanded }) { Text(if (expanded) "Hide item changes" else "Show ${patch.changes.size} changes") } }
            if (expanded) items(patch.changes) { Text("• $it", style = MaterialTheme.typography.bodySmall) }
        }
    }, confirmButton = { Button(model::apply, enabled = !state.busy) { Text("Back up and apply") } }, dismissButton = { TextButton(model::dismiss) { Text("Cancel") } }) }
}

@Composable internal fun ApplyOutcomeDialog(outcome: ApplyOutcome, onDismiss: () -> Unit) {
    var expanded by remember(outcome) { mutableStateOf(false) }
    val accent = if (outcome.succeeded) Color(0xFF218548) else Color(0xFFB3261E)
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("apply-outcome-dialog"),
        title = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(88.dp).background(accent.copy(alpha = .12f), CircleShape),
                    contentAlignment = Alignment.Center) {
                    Text(if (outcome.succeeded) "✓" else "!", color = accent, fontSize = 56.sp,
                        fontWeight = FontWeight.Bold, modifier = Modifier.testTag("apply-outcome-symbol"))
                }
                Text(if (outcome.succeeded) "Changes applied" else "Changes not completed", style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(outcome.packageName, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(if (outcome.succeeded) "${outcome.fileCount} files written and verified. Open the game to confirm the result."
                    else "This transaction did not complete. Check the failure reason and backup status.")
                TextButton({ expanded = !expanded }, modifier = Modifier.testTag("apply-outcome-toggle")) {
                    Text(if (expanded) "Hide details" else "Show details")
                }
                if (expanded) LazyColumn(Modifier.fillMaxWidth().heightIn(max = 280.dp).testTag("apply-outcome-details"),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    item { Text("Succeeded (${outcome.successful.size})", fontWeight = FontWeight.SemiBold) }
                    items(outcome.successful) { Text(it, style = MaterialTheme.typography.bodySmall) }
                    item { Text("Failed (${outcome.failed.size})", fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 6.dp)) }
                    if (outcome.failed.isEmpty()) item { Text("None", style = MaterialTheme.typography.bodySmall) }
                    else items(outcome.failed) { Text(it, style = MaterialTheme.typography.bodySmall, color = accent) }
                }
            }
        },
        confirmButton = { Button(onDismiss) { Text("Done") } }
    )
}

@Composable internal fun Panel(title: String? = null, help: HelpTopic? = null, content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = .97f), contentColor = MaterialTheme.colorScheme.onSurface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .6f))) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (title != null) FeatureTitle(title, help)
            content()
        }
    }
}
@Composable internal fun Status(state: AssistantState) {
    Panel { if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth()); Text(state.message, style = MaterialTheme.typography.bodySmall) }
}
@Composable private fun Section(title: String, description: String) {
    Column(Modifier.padding(horizontal = 4.dp, vertical = 4.dp)) { Text(title, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold); Text(description, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
}
@Composable internal fun CheckLine(label: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).toggleable(checked, enabled = enabled, role = Role.Checkbox, onValueChange = onChange).padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, null, enabled = enabled)
        Text(label, Modifier.weight(1f).padding(start = 4.dp), style = MaterialTheme.typography.bodyMedium)
    }
}
