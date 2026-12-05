package com.example.soul_knight_save_editor.unlock

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns

data class FreeDocumentRead(val documents: List<FreeDocument>, val ignored: List<String>)

object FreeEditDocuments {
    private class TooLarge : IllegalArgumentException("File exceeds the size limit")
    fun createDirectory(context: Context, tree: Uri): Uri {
        BackupDestination.validate(tree)
        require(context.contentResolver.persistedUriPermissions.any { it.uri == tree && it.isReadPermission && it.isWritePermission }) { "Edit folder access has expired. Select it again" }
        val name = "Free Edit-${System.currentTimeMillis()}-${java.util.UUID.randomUUID().toString().take(6)}"
        return DocumentsContract.createDocument(context.contentResolver, BackupDestination.document(tree), DocumentsContract.Document.MIME_TYPE_DIR, name)
            ?: error("Unable to create the Free Edit folder")
    }
    fun write(context: Context, directory: Uri, documents: List<FreeDocument>): List<Uri> = documents.map { document ->
        val uri = DocumentsContract.createDocument(context.contentResolver, directory,
            when {
                document.name.endsWith(".json") -> "application/json"
                document.name.endsWith(".xml") -> "application/xml"
                else -> "application/octet-stream"
            }, document.name)
            ?: error("Unable to create ${document.name}")
        context.contentResolver.openOutputStream(uri, "w")?.use { it.write(document.bytes) } ?: error("Unable to export ${document.name}")
        val check = context.contentResolver.openInputStream(uri)?.use { readBounded(it, UnlockEngine.MAX_BYTES) } ?: error("Unable to re-read the export file")
        require(UnlockEngine.sha(check) == document.hash) { "Export file re-read verification failed" }
        uri
    }
    private fun readBounded(input: java.io.InputStream, limit: Int): ByteArray {
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val size = input.read(buffer)
            if (size < 0) break
            if (output.size() + size > limit) throw TooLarge()
            output.write(buffer, 0, size)
        }
        return output.toByteArray()
    }
    private fun name(context: Context, uri: Uri): String = context.contentResolver.query(uri,
        arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getString(0) else null
    } ?: uri.lastPathSegment.orEmpty()
    fun readUris(context: Context, uris: List<Uri>): FreeDocumentRead {
        require(uris.size <= 256) { "At most 256 files can be compared at once" }
        var total = 0L
        val ignored = mutableListOf<String>()
        val documents = uris.distinct().mapNotNull { uri ->
            val name = name(context, uri)
            val bytes = try { context.contentResolver.openInputStream(uri)?.use { readBounded(it, UnlockEngine.MAX_BYTES) }
                ?: error("Unable to read $name") } catch (_: TooLarge) { ignored += "$name (exceeds the per-file size limit)"; return@mapNotNull null }
            if (bytes.isEmpty()) { ignored += "$name (empty file)"; null }
            else {
                total += bytes.size
                require(total <= BackupArchive.MAX_TOTAL_BYTES) { "The total size of files to compare exceeds 64 MiB" }
                FreeDocument(uri.toString(), name, bytes)
            }
        }
        return FreeDocumentRead(documents, ignored)
    }
    fun readDirectory(context: Context, directory: Uri): FreeDocumentRead {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(directory, DocumentsContract.getDocumentId(directory))
        val uris = mutableListOf<Uri>()
        val ignored = mutableListOf<String>()
        context.contentResolver.query(children, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE), null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                require(uris.size + ignored.size < 256) { "There are too many files in the folder. Use “Choose file to import” instead" }
                if (cursor.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) ignored += cursor.getString(1) + "(subdirectory)"
                else uris += DocumentsContract.buildDocumentUriUsingTree(directory, cursor.getString(0))
            }
        } ?: error("Unable to read the edit folder. Grant access again or choose a file to import")
        val read = readUris(context, uris)
        return read.copy(ignored = ignored + read.ignored)
    }
    fun find(context: Context, directory: Uri, name: String): Uri {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(directory, DocumentsContract.getDocumentId(directory))
        context.contentResolver.query(children, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) if (cursor.getString(1) == name)
                return DocumentsContract.buildDocumentUriUsingTree(directory, cursor.getString(0))
        }
        error("The original export file was moved or renamed. Open the folder to check, or choose a file to import")
    }
    fun children(context: Context, directory: Uri): List<Uri> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(directory, DocumentsContract.getDocumentId(directory))
        val result = mutableListOf<Uri>()
        context.contentResolver.query(children, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID), null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                require(result.size < 256) { "There are too many files in the folder. Open them one at a time" }
                result += DocumentsContract.buildDocumentUriUsingTree(directory, cursor.getString(0))
            }
        } ?: error("Unable to read the edit folder. Select the folder permission again")
        return result
    }
    /** Always show a chooser, including when a default handler was previously selected. */
    fun chooser(uri: Uri, directory: Boolean, mime: String = "text/plain", documents: List<Uri> = emptyList()): Intent {
        val grants = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val target = Intent(if (directory) Intent.ACTION_VIEW else Intent.ACTION_EDIT).apply {
            setDataAndType(uri, if (directory) DocumentsContract.Document.MIME_TYPE_DIR else mime)
            clipData = ClipData.newRawUri("Free Edit", uri)
            // Document IDs may encode slashes inside a single URI path segment. Directory
            // prefix grants alone therefore need not cover child document URIs. Grant the
            // exported children explicitly so the selected app can edit their contents.
            if (directory) documents.distinct().forEach { clipData!!.addItem(ClipData.Item(it)) }
            addFlags(grants or if (directory) Intent.FLAG_GRANT_PREFIX_URI_PERMISSION else 0)
        }
        return Intent.createChooser(target, if (directory) "Choose an app to open the folder" else "Choose an app to edit the file").apply {
            if (!directory) putExtra(Intent.EXTRA_ALTERNATE_INTENTS, arrayOf(Intent(target).setAction(Intent.ACTION_VIEW)))
        }
    }
}
