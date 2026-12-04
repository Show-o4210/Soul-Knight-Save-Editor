package com.example.soul_knight_save_editor.unlock

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.ViewModelProvider

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val model = ViewModelProvider(this)[AssistantModel::class.java]
        val folderPicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) result.data?.data?.let(model::folder)
        }
        // Browse via the system directory UI; returning must never change the destination or import data.
        val folderBrowser = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { }
        val backupPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            uri?.let(model::importBackup)
        }
        val freeFolderPicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) result.data?.data?.let(model::freeFolder)
        }
        val freeFilePicker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            if (uris.isNotEmpty()) model.freeImport(uris)
        }
        fun chooseFolder() {
            runCatching {
                folderPicker.launch(BackupDestination.pickerIntent(model.state.folder?.let(android.net.Uri::parse)))
            }.onFailure { model.notice("Unable to open the system folder picker. Make sure a file manager is enabled on your device.") }
        }
        fun openFolder() {
            val uri = model.state.folder?.let(android.net.Uri::parse)
            if (uri == null) { chooseFolder(); return }
            // Android 9 DocumentsUI can crash on ACTION_VIEW of a tree-document URI.
            // OPEN_DOCUMENT_TREE + INITIAL_URI uses its supported navigation path instead.
            runCatching { folderBrowser.launch(BackupDestination.pickerIntent(uri)) }
                .onFailure { model.notice("The backup is still kept. The folder could not be opened automatically; open it in your system file manager:" + BackupDestination.label(uri)) }
        }
        setContent {
            val state = model.state
            LaunchedEffect(state.openFolderRequest) {
                if (state.openFolderRequest != null) {
                    model.consumedFolderRequest()
                    openFolder()
                }
            }
            LaunchedEffect(state.freeOpenRequest) {
                state.freeOpenRequest?.let { uri ->
                    model.consumedFreeOpen()
                    runCatching { startActivity(FreeEditDocuments.chooser(android.net.Uri.parse(uri), state.freeOpenDirectory, state.freeOpenMime,
                        state.freeOpenDocuments.map(android.net.Uri::parse))) }
                        .onFailure { model.notice("Files exported. The app picker could not be opened; install an app that can handle this folder or file, or use Select files to import instead.") }
                }
            }
            AssistantApp(model, ::chooseFolder, ::openFolder, {
                runCatching { backupPicker.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) }
                    .onFailure { model.notice("Unable to open the backup file picker. Check your system file manager.") }
            }, {
                runCatching { freeFolderPicker.launch(BackupDestination.pickerIntent(model.state.freeFolder?.let(android.net.Uri::parse))) }
                    .onFailure { model.notice("Unable to open the Free Edit folder picker.") }
            }, {
                runCatching { freeFilePicker.launch(arrayOf("*/*")) }.onFailure { model.notice("Unable to open the file picker.") }
            })
        }
    }
}
