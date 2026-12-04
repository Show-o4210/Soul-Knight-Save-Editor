package com.example.soul_knight_save_editor.unlock

import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable internal fun FreeEditPage(model: AssistantModel, chooseFolder: () -> Unit, chooseFiles: () -> Unit, modifier: Modifier) {
    val state = model.state
    var showIgnored by remember(state.freeReview) { mutableStateOf(false) }
    val session = state.freeSession?.takeIf { it.snapshot.packageName == state.packageName }
    var showSources by remember(session?.id) { mutableStateOf(session == null) }
    var showExports by remember(session?.id) { mutableStateOf(false) }
    LazyColumn(modifier.testTag("free-edit-page"), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 18.dp)) {
        item { Panel("Free Edit") {
            Text("Export .data and XML → edit in an external app → import and write back", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text("Only format and encoding are checked; fields, mirrors, and shard relationships are not fixed. Any in-game issues caused by your own edits are your responsibility; a backup is made automatically before writing.", style = MaterialTheme.typography.bodySmall)
            Text(state.packageName, style = MaterialTheme.typography.labelSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ model.tab(WorkspaceTabs.saves) }, enabled = !state.busy) { Text("Switch game version") }
                OutlinedButton(model::freeScan, enabled = !state.busy && state.pending.isEmpty()) { Text("Load files") }
            }
        } }
        item { Status(state) }
        if (state.pending.isNotEmpty()) item { Panel {
            Text("There is an unfinished transaction. Restore it first.")
            Button({ model.page(AssistantPage.BACKUPS) }, enabled = !state.busy) { Text("Backup & restore") }
        } }
        item { Panel("Export location") {
            Text(state.freeFolder?.let { BackupDestination.label(Uri.parse(it)) } ?: "Choose a local folder for external apps to edit.")
            OutlinedButton(chooseFolder, enabled = !state.busy) { Text(if (state.freeFolder == null) "Choose export folder" else "Change export folder") }
            Text("Each export creates its own subfolder, then the app picker opens. You can choose a file manager or pick an editing app for each file.", style = MaterialTheme.typography.bodySmall)
            Text("XML is checked by default; it is exported as-is and written back to the original config file. If a source contains .data.new, the read mode is kept; if you explicitly change the XML switch, the changed value is written back. Legacy-format sources only have existing read switches set to 0.", style = MaterialTheme.typography.bodySmall)
            if (state.freeAccounts.size > 1) {
                Text("Shards without an account file name use the local read switch of this account:", style = MaterialTheme.typography.bodySmall)
                state.freeAccounts.forEach { account ->
                    Row {
                        RadioButton(state.freeAccount == account, { model.freeAccount(account) }, enabled = !state.busy)
                        Text(if (account.isEmpty()) "Default account" else "Account …${account.takeLast(4)}", Modifier.padding(top = 12.dp))
                    }
                }
            }
            if (state.freeSources.isNotEmpty()) {
                TextButton({ showSources = !showSources }) { Text(if (showSources) "Hide files to export" else "Choose files to export") }
                TextButton({ state.freeSources.forEach { model.freeSelect(it.path, true) } }, enabled = !state.busy) { Text("Select all .data and XML") }
                TextButton({ state.freeSources.forEach { model.freeSelect(it.path, false) } }, enabled = !state.busy) { Text("Clear selection") }
                Button(model::freeExport, enabled = !state.busy && state.pending.isEmpty() && state.freeFolder != null && state.freeSelected.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth().testTag("free-export")) { Text("Decode and export ${state.freeSelected.size} files") }
            }
        } }
        if (showSources) items(state.freeSources, key = { "source:${it.path}" }) { source -> Panel {
            val label = if (source.codec == FreeCodec.PREFS_XML) "shared_prefs/${source.path.substringAfterLast('/')}"
                else "files/${source.path.substringAfter("/files/")}"
            CheckLine(label, source.path in state.freeSelected, !state.busy) { model.freeSelect(source.path, it) }
            Text(source.codec.label, style = MaterialTheme.typography.bodySmall)
        } }
        if (session == null && model.canResumeFree()) item { Panel {
            OutlinedButton(model::freeResume, enabled = !state.busy) { Text("Resume last export") }
        } }
        if (session != null) {
            item { Panel("External editing and import") {
                Text(runCatching { DocumentsContract.getDocumentId(Uri.parse(session.directory)).replace("primary:", "Internal storage / ") }.getOrDefault("Last export folder"), style = MaterialTheme.typography.bodySmall)
                OutlinedButton(model::freeOpenDirectory, enabled = !state.busy, modifier = Modifier.testTag("free-open-directory")) { Text("Open folder (choose app)") }
                Text("Import after editing. Extra files are compared by hash, then matched by file name prefix; if there are several different edited versions, you choose one. Unmatched files stay in the original folder and are not written to the game.", style = MaterialTheme.typography.bodySmall)
                Button({ model.freeImport() }, enabled = !state.busy && state.pending.isEmpty(), modifier = Modifier.fillMaxWidth().testTag("free-import-directory")) { Text("Import from export folder") }
                OutlinedButton(chooseFiles, enabled = !state.busy && state.pending.isEmpty(), modifier = Modifier.fillMaxWidth()) { Text("Choose files to import") }
                TextButton({ showExports = !showExports }) { Text(if (showExports) "Hide export files" else "Open each file (${session.entries.size})") }
            } }
            if (showExports) items(session.entries, key = { "export:${it.path}" }) { entry -> Panel {
                Text(entry.name, fontWeight = FontWeight.SemiBold)
                OutlinedButton({ model.freeOpenFile(entry) }, enabled = !state.busy) { Text("Open file (choose app)") }
            } }
        }
        state.freeReview?.let { review ->
            item { Panel("Import comparison") {
                Text("${review.changed} changed · ${review.unresolved} to choose · ${review.ignored.size} files ignored")
                if (review.ignored.isNotEmpty()) {
                    TextButton({ showIgnored = !showIgnored }) { Text(if (showIgnored) "Hide ignored files" else "View ignored files") }
                    if (showIgnored) Text(review.ignored.joinToString("\n"), style = MaterialTheme.typography.bodySmall)
                }
            } }
            items(review.matches, key = { "match:${it.entry.path}" }) { match -> Panel {
                Text(match.entry.name, fontWeight = FontWeight.SemiBold)
                Text(when {
                    match.selected == FreeImportReview.SKIP -> "Not imported"
                    match.candidates.isEmpty() -> "No matching file; original save kept"
                    match.selected == null -> "Multiple different edited versions found; choose one"
                    match.chosen!!.document.hash == match.entry.plainHash -> "Same as the exported content; no write needed"
                    else -> "Selected: ${match.chosen!!.document.name} · ${match.chosen!!.matchedBy} match"
                }, style = MaterialTheme.typography.bodySmall)
                if (match.candidates.size > 1 || match.selected == FreeImportReview.SKIP) match.candidates.forEach { candidate ->
                    Row {
                        RadioButton(match.selected == candidate.document.id, { model.freeChoose(match.entry.path, candidate.document.id) }, enabled = !state.busy)
                        Text("${candidate.document.name}\n${candidate.matchedBy} · ${candidate.document.hash.take(12)}", Modifier.weight(1f).padding(top = 8.dp), style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (match.candidates.isNotEmpty()) TextButton({ model.freeChoose(match.entry.path, FreeImportReview.SKIP) }, enabled = !state.busy) { Text("Don't import this file") }
            } }
            item {
                if (!state.personalUseAccepted) OutlinedButton(model::requestConsent) { Text("Confirm personal use terms") }
                Button(model::freePreview, enabled = !state.busy && state.pending.isEmpty() && state.personalUseAccepted && review.unresolved == 0 && review.changed > 0,
                    modifier = Modifier.fillMaxWidth().testTag("free-preview")) { Text("Preview repack and write-back") }
            }
        }
    }
}
