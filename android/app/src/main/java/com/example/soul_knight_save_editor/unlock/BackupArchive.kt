package com.example.soul_knight_save_editor.unlock

import kotlinx.serialization.json.*
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class BackupPayload(val packageName: String, val user: Int, val files: List<SaveFile>, val kind: String = "local-save")
data class BackupInfo(val file: File, val packageName: String, val kind: String, val createdAt: Long, val count: Int)

/** Bounded local archive format. Restore destinations always come from validated relative paths. */
object BackupArchive {
    const val MAX_TOTAL_BYTES = 64 * 1024 * 1024
    private val relativePath = Regex("^(files/(?:[A-Za-z0-9_.-]+/)?[A-Za-z0-9_.-]+${SaveLayout.DATA_SUFFIX}|shared_prefs/[A-Za-z0-9_.-]+\\.xml)$")
    private fun relative(payload: BackupPayload, file: SaveFile): String {
        val prefixes = listOf("/data/user/${payload.user}/${payload.packageName}/") +
            if (payload.user == 0) listOf("/data/data/${payload.packageName}/") else emptyList()
        val prefix = prefixes.firstOrNull { file.path.startsWith(it) } ?: error("The backup files do not belong to the selected app")
        val path = file.path.removePrefix(prefix)
        require(relativePath.matches(path) && ".." !in path) { "The backup contains files outside the allowed scope" }
        return path
    }

    fun validate(payload: BackupPayload) {
        require(Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$").matches(payload.packageName) && payload.user in 0..100000)
        require(payload.kind in setOf("local-save", "pre-change"))
        require(payload.files.size in 1..128)
        require(payload.files.all { it.bytes.size in 1..UnlockEngine.MAX_BYTES }) { "A file is empty or exceeds the current backup size limit" }
        require(payload.files.sumOf { it.bytes.size.toLong() } <= MAX_TOTAL_BYTES)
        val paths = payload.files.map { relative(payload, it) }
        require(paths.distinct().size == paths.size) { "Duplicate backup path" }
    }

    fun create(directory: File, payload: BackupPayload): BackupInfo {
        validate(payload)
        val paths = payload.files.map { relative(payload, it) }
        require(directory.isDirectory || directory.mkdirs())
        val now = System.currentTimeMillis()
        val name = "soul-save-$now-${UUID.randomUUID().toString().take(8)}.zip"
        val file = File(directory, name)
        val temporary = File(directory, "$name.pending")
        require(temporary.createNewFile())
        val manifest = buildJsonObject {
            put("schema", 1); put("kind", payload.kind); put("package", payload.packageName)
            put("user", payload.user); put("createdAt", now)
            put("scope", if (payload.kind == "local-save") "local .data/.data.new files, native _temp recovery candidates and identified PlayerPrefs" else "originals of files changed by this assistant")
            put("files", JsonArray(payload.files.mapIndexed { index, source -> buildJsonObject {
                put("path", paths[index]); put("bytes", source.bytes.size); put("sha256", UnlockEngine.sha(source.bytes))
                put("owner", source.owner); put("mode", source.mode); put("context", source.context)
            } }))
        }
        FileOutputStream(temporary).use { stream ->
            val zip = ZipOutputStream(stream)
            zip.putNextEntry(ZipEntry("manifest.json")); zip.write(manifest.toString().toByteArray()); zip.closeEntry()
            payload.files.forEachIndexed { index, source ->
                zip.putNextEntry(ZipEntry("payload/${paths[index]}")); zip.write(source.bytes); zip.closeEntry()
            }
            zip.finish(); zip.flush(); stream.fd.sync()
        }
        verify(temporary)
        check(temporary.renameTo(file)) { "The backup was not saved completely; no files were overwritten" }
        return BackupInfo(file, payload.packageName, payload.kind, now, payload.files.size)
    }

    fun verify(file: File): BackupInfo {
        var manifest: JsonObject? = null
        val actual = linkedMapOf<String, Pair<Long, String>>()
        var total = 0L
        val names = mutableSetOf<String>()
        ZipInputStream(file.inputStream().buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                require(!entry.isDirectory && names.add(entry.name) && names.size <= 129) { "Invalid backup entry" }
                val limit = if (entry.name == "manifest.json") 512 * 1024 else UnlockEngine.MAX_BYTES
                if (entry.name != "manifest.json") require(entry.name.startsWith("payload/") && relativePath.matches(entry.name.removePrefix("payload/")) && ".." !in entry.name) { "Invalid backup path" }
                val bytes = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val n = zip.read(buffer)
                    if (n < 0) break
                    total += n
                    require(bytes.size() + n <= limit && total <= MAX_TOTAL_BYTES + 512 * 1024) { "The backup exceeds the supported size" }
                    bytes.write(buffer, 0, n)
                }
                if (entry.name == "manifest.json") manifest = Json.parseToJsonElement(UnlockEngine.utf8(bytes.toByteArray())).jsonObject
                else actual[entry.name.removePrefix("payload/")] = bytes.size().toLong() to UnlockEngine.sha(bytes.toByteArray())
                zip.closeEntry()
            }
        }
        val metadata = requireNotNull(manifest) { "The backup is missing its verification manifest" }
        require(metadata["schema"]?.jsonPrimitive?.int == 1)
        require(SaveLayout.packagePattern.matches(metadata.getValue("package").jsonPrimitive.content))
        require(metadata.getValue("user").jsonPrimitive.int in 0..100000)
        require(metadata.getValue("kind").jsonPrimitive.content in setOf("local-save", "pre-change"))
        val expected = metadata.getValue("files").jsonArray
        require(expected.isNotEmpty() && expected.size == actual.size)
        val paths = expected.map { it.jsonObject.getValue("path").jsonPrimitive.content }
        require(paths.distinct().size == paths.size)
        expected.forEach { item ->
            val obj = item.jsonObject
            require(actual[obj.getValue("path").jsonPrimitive.content] == (obj.getValue("bytes").jsonPrimitive.long to obj.getValue("sha256").jsonPrimitive.content)) { "Backup verification mismatch" }
        }
        return BackupInfo(file, metadata.getValue("package").jsonPrimitive.content, metadata.getValue("kind").jsonPrimitive.content,
            metadata.getValue("createdAt").jsonPrimitive.long, expected.size)
    }

    fun read(file: File): BackupPayload {
        verify(file)
        java.util.zip.ZipFile(file).use { zip ->
            val metadata = Json.parseToJsonElement(zip.getInputStream(zip.getEntry("manifest.json")).use { it.reader(Charsets.UTF_8).readText() }).jsonObject
            val pkg = metadata.getValue("package").jsonPrimitive.content
            val user = metadata.getValue("user").jsonPrimitive.int
            val files = metadata.getValue("files").jsonArray.map { item ->
                val entry = item.jsonObject
                val path = entry.getValue("path").jsonPrimitive.content
                val bytes = zip.getInputStream(zip.getEntry("payload/$path")).use { it.readBytes() }
                require(UnlockEngine.sha(bytes) == entry.getValue("sha256").jsonPrimitive.content) { "The backup changed while it was being read" }
                SaveFile("/data/user/$user/$pkg/$path", bytes, entry.getValue("owner").jsonPrimitive.content,
                    entry.getValue("mode").jsonPrimitive.content, entry.getValue("context").jsonPrimitive.content)
            }
            return BackupPayload(pkg, user, files, metadata.getValue("kind").jsonPrimitive.content).also(::validate)
        }
    }
    fun list(directory: File): List<BackupInfo> = directory.listFiles().orEmpty().filter { it.isFile && it.extension == "zip" }
        .mapNotNull { runCatching { verify(it) }.getOrNull() }.sortedByDescending { it.createdAt }
}
