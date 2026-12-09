// SPDX-License-Identifier: MIT
package moe.keydroid.app

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.OpenableColumns
import android.system.Os
import android.system.OsConstants
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

enum class ThemeMode(val key: String) { FOLLOW_SYSTEM("system"), DARK("dark"), LIGHT("light") }
enum class PatchKind { TRANSLATION, UNCENSOR, FIX }
enum class PatchSupport { SUPPORTED, APPLIED, UNSUPPORTED }

@Serializable
data class PatchEntry(
    val id: String, val name: String, val kind: PatchKind, val enabled: Boolean,
    val supported: Boolean, val summary: String, val warningDetail: String? = null,
    val unsupportedReason: String? = null, val targetFiles: List<String> = emptyList(),
)

@Serializable
data class PatchConflict(
    val patchAId: String, val patchAName: String, val patchBId: String, val patchBName: String,
    val overlappingFiles: List<String>,
)

data class GameEntry(
    val probe: GameProbeResult, val sizeBytes: Long, val coverFile: File?,
    val lastPlayedAt: Long?, val saveCount: Int, val patches: List<PatchEntry>,
    val conflicts: List<PatchConflict>,
)

enum class ImportStage { PREPARING, EXTRACTING, PROBING, DONE, FAILED, CANCELLED }

data class ImportTaskState(
    val id: String, val fileName: String, val stage: ImportStage, val progress: Float,
    val processedBytes: Long, val totalBytes: Long, val message: String? = null,
    val technicalDetail: String? = null,
)

data class DiagnosticsReport(
    val abi: String, val androidVersion: String, val sdkInt: Int, val pageSizeBytes: Long,
    val keydroidCommit: String, val siglusCommit: String, val storagePath: String,
    val storageBytes: Long, val logs: String,
)

class ImportException(val userMessage: String, val technicalDetail: String, cause: Throwable? = null) :
    IOException(userMessage, cause)

fun formatByteSize(bytes: Long): String {
    val units = listOf("B", "KB", "MB", "GB", "TB", "PB", "EB")
    var value = bytes.coerceAtLeast(0).toDouble()
    var unit = 0
    while (value >= 1024 && unit < units.lastIndex) { value /= 1024; unit++ }
    val digits = if (unit == 0 || value >= 100) 0 else if (value >= 10) 1 else 2
    val formatted = String.format(Locale.ROOT, "%.${digits}f", value)
    return (if (digits == 0) formatted else formatted.trimEnd('0').trimEnd('.')) + " " + units[unit]
}

fun detectPatchConflicts(entries: List<PatchEntry>): List<PatchConflict> {
    val active = entries.filter { it.enabled && it.supported }
    fun key(path: String) = path.replace('\\', '/').lowercase(Locale.ROOT)
    val targets = active.map { it.targetFiles.filter(String::isNotBlank).distinctBy(::key) }
    val keys = targets.map { paths -> paths.map(::key).toSet() }
    return buildList {
        for (a in active.indices) for (b in a + 1 until active.size) {
            val overlap = targets[a].filter { key(it) in keys[b] }
            if (overlap.isNotEmpty()) add(PatchConflict(active[a].id, active[a].name,
                active[b].id, active[b].name, overlap))
        }
    }
}

fun isPlayableEngine(info: GameProbeResult): Boolean =
    info.supported && (info.engine == "siglus" || info.engine == "reallive")

fun sanitizeRelativeZipEntry(entryName: String): String? {
    if (entryName.startsWith('/') || '\\' in entryName || ':' in entryName ||
        entryName.any { it.code < 32 }) return null
    val parts = entryName.split('/')
    if (".." in parts) return null
    return parts.filter { it.isNotEmpty() && it != "." }.joinToString("/").ifEmpty { null }
}

private val saveNames = listOf("savedata", "save_chs", "savedata_rs", "SAVEDATA")
private val systemSaves = setOf("global", "read", "config")
private val fontExtensions = setOf("ttf", "otf", "ttc")
private val manifestJson = Json { ignoreUnknownKeys = true }
private val prefsLock = Any()
private val manifestLock = Any()

private fun directory(dir: File): File = dir.also {
    if (!it.isDirectory && !it.mkdirs() && !it.isDirectory) throw IOException("Cannot create directory: $it")
}

private fun cleanName(name: String): String =
    name.replace(Regex("""[\p{Cntrl}/\\:*?"<>|]"""), "_").trim().trim('.').take(96).ifBlank { "game" }

private fun child(root: File, relative: String): File {
    val safe = sanitizeRelativeZipEntry(relative) ?: throw IOException("Invalid relative path: $relative")
    val path = File(root, safe)
    if (!path.canonicalFile.toPath().startsWith(root.canonicalFile.toPath()) ||
        path.canonicalFile != File(root.canonicalFile, safe)) throw IOException("Path leaves its directory: $relative")
    return path
}

private fun treeFiles(dir: File) = dir.walkTopDown()
    .onEnter { !Files.isSymbolicLink(it.toPath()) }
    .filter { !Files.isSymbolicLink(it.toPath()) && it.isFile }

private fun saveDirs(root: File) = root.listFiles().orEmpty().filter {
    it.name in saveNames && it.isDirectory && !Files.isSymbolicLink(it.toPath())
}

private fun moveNew(source: File, parent: File, name: String, isFont: Boolean = false): File {
    val ext = if (isFont) "." + name.substringAfterLast('.') else ""
    val stem = name.removeSuffix(ext)
    var index = 1
    while (true) {
        val dest = child(parent, if (index == 1) name else "$stem ($index)$ext")
        // Serialize collision selection for concurrent imports in the launcher process.
        synchronized(prefsLock) {
            if (!dest.exists()) {
                Files.move(source.toPath(), dest.toPath())
                return dest
            }
        }
        index++
    }
}

class GameRepository(context: Context) {
    private val app = context.applicationContext
    private val resolver get() = app.contentResolver
    private val prefs = app.getSharedPreferences("keydroid.library", Context.MODE_PRIVATE)
    private val base get() = app.getExternalFilesDir(null) ?: throw IOException("游戏存储暂时不可用")
    val gamesDir get() = directory(File(base, "games"))
    val fontsDir get() = directory(File(base, "fonts"))
    private val covers get() = File(app.cacheDir, "probe_covers")

    var themeMode: ThemeMode
        get() = ThemeMode.entries.find { it.key == prefs.getString("theme", null) } ?: ThemeMode.DARK
        set(value) { prefs.edit().putString("theme", value.key).apply() }

    var defaultFontPath: String?
        get() = if (prefs.contains("font")) prefs.getString("font", "")?.takeIf(String::isNotBlank)
        else listFonts().firstOrNull()?.absolutePath
        set(value) { prefs.edit().putString("font", value?.takeIf(String::isNotBlank) ?: "").apply() }

    var customRoots: Set<String>
        get() = prefs.getStringSet("roots", emptySet()).orEmpty().toSet()
        set(value) {
            val paths = value.map { File(it).also { f -> require(f.isAbsolute) }.canonicalPath }.toSet()
            prefs.edit().putStringSet("roots", paths).apply()
        }

    fun markPlayed(gameId: String, at: Long = System.currentTimeMillis()) {
        prefs.edit().putLong("played:$gameId", at).apply()
    }

    fun getNlsOverride(gameId: String): String? = prefs.getString("nls:$gameId", null)
    fun setNlsOverride(gameId: String, value: String?) {
        prefs.edit().putString("nls:$gameId", value?.takeIf(String::isNotBlank)).apply()
    }

    fun listFonts(): List<File> = fontsDir.listFiles().orEmpty().filter {
        it.isFile && !Files.isSymbolicLink(it.toPath()) && it.extension.lowercase(Locale.ROOT) in fontExtensions
    }.sortedWith(compareBy({ it.name.lowercase(Locale.ROOT) }, { it.name }))

    private fun input(uri: Uri): InputStream =
        resolver.openInputStream(uri) ?: throw IOException("Cannot open $uri")

    private fun metadata(uri: Uri): Pair<String, Long> {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use {
            if (it.moveToFirst()) return (it.getString(0) ?: "game") to
                (if (it.isNull(1)) 0L else it.getLong(1).coerceAtLeast(0))
        }
        return (uri.lastPathSegment?.substringAfterLast('/') ?: "game") to 0L
    }

    fun importFont(uri: Uri): File {
        val name = metadata(uri).first
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (ext !in fontExtensions) throw ImportException("请选择 TTF、OTF 或 TTC 字体", name)
        val dir = fontsDir
        val tmp = File.createTempFile(".font-", ".tmp", dir)
        try {
            input(uri).use { src -> tmp.outputStream().use { src.copyTo(it) } }
            if (tmp.length() == 0L) throw ImportException("字体文件为空", name)
            return moveNew(tmp, dir, cleanName(name.substringBeforeLast('.')) + "." + ext, true)
        } finally { tmp.delete() }
    }

    fun computeStorageBytes(): Long = treeFiles(gamesDir).sumOf(File::length) + treeFiles(fontsDir).sumOf(File::length)

    fun recordLog(message: String) = log(message)

    private fun log(message: String) = synchronized(prefsLock) {
        val line = "${System.currentTimeMillis()} ${message.replace('\n', ' ').take(500)}"
        val lines = (prefs.getString("logs", "").orEmpty().lines().filter(String::isNotBlank) + line).takeLast(40)
        prefs.edit().putString("logs", lines.joinToString("\n")).apply()
    }

    fun diagnosticsReport() = DiagnosticsReport(
        Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown", Build.VERSION.RELEASE, Build.VERSION.SDK_INT,
        Os.sysconf(OsConstants._SC_PAGESIZE), BuildConfig.KEYDROID_COMMIT, BuildConfig.SIGLUS_RS_COMMIT,
        base.absolutePath, computeStorageBytes(), prefs.getString("logs", "").orEmpty(),
    )

    fun scanGames(filterEngine: String? = null): List<GameEntry> {
        val found = linkedMapOf<String, GameProbeResult>()
        val excluded = File(base, "probe_sample").canonicalFile.toPath()
        fun scan(root: File, depth: Int) {
            val path = root.canonicalFile.toPath()
            if (!root.isDirectory || path.startsWith(excluded)) return
            if (excluded.startsWith(path)) {
                if (depth > 0) root.listFiles().orEmpty().filter { it.isDirectory && !it.isHidden }.forEach { scan(it, depth - 1) }
                return
            }
            NativeProbe.scan(root, depth, covers).onFailure { log("扫描失败 $root: $it") }.getOrNull().orEmpty()
                .filter { !File(it.root).canonicalFile.toPath().startsWith(excluded) &&
                    (filterEngine == null || it.engine.equals(filterEngine, true)) }
                .forEach { found[it.id] = it }
        }
        (listOf(gamesDir) + customRoots.sorted().map(::File)).forEach { scan(it, 2) }
        return found.values.map { scanned ->
            val root = File(scanned.root)
            val probe = getNlsOverride(scanned.id)?.let { NativeProbe.probe(root, it, covers).getOrNull() } ?: scanned
            val patches = try { readPatches(root) } catch (e: Exception) {
                log("无法读取补丁清单 $root: ${e.message}"); emptyList()
            }
            val saves = saveDirs(root).sumOf { dir -> treeFiles(dir).count { file ->
                file.extension.equals("sav", true) && file.nameWithoutExtension.lowercase(Locale.ROOT) !in systemSaves
            } }
            GameEntry(probe, treeFiles(root).sumOf(File::length), probe.cover?.let(::File)?.takeIf(File::isFile),
                prefs.getLong("played:${probe.id}", 0L).takeIf { it > 0 }, saves, patches, detectPatchConflicts(patches))
        }
    }

    private fun manifest(root: File) = child(root, "patches/manifest.json")

    private fun manifestEntries(doc: JsonElement): JsonArray = when (doc) {
        is JsonArray -> doc
        is JsonObject -> doc.getValue("patches").jsonArray
        else -> throw IOException("Invalid patch manifest")
    }

    private fun readPatches(root: File): List<PatchEntry> {
        val file = manifest(root)
        val entries = if (file.isFile) manifestEntries(manifestJson.parseToJsonElement(file.readText())).map {
            manifestJson.decodeFromJsonElement<PatchEntry>(it)
        } else emptyList()
        val variants = root.listFiles().orEmpty().filter { it.isFile &&
            (it.name.equals("Scene.chs", true) || it.name.equals("Gameexe.chs", true)) }
        return if (variants.isEmpty() || entries.any { it.id == "local-chs" }) entries else entries + PatchEntry(
            "local-chs", "本地汉化文件", PatchKind.TRANSLATION, false, false,
            variants.joinToString { it.name }, unsupportedReason = "当前播放器不能直接使用这些文件",
            targetFiles = variants.map { if (it.name.equals("Scene.chs", true)) "Scene.pck" else "Gameexe.dat" },
        )
    }

    // This stores the requested selection only. It never renames, applies or rolls back game assets.
    fun togglePatch(gameRoot: File, patchId: String, enabled: Boolean) = updatePatches(gameRoot, patchId, enabled)
    fun restoreOriginal(gameRoot: File) = updatePatches(gameRoot, null, false)

    private fun updatePatches(root: File, id: String?, enabled: Boolean) = synchronized(manifestLock) {
        val file = manifest(root)
        if (!file.isFile) {
            if (id != null) throw IOException("这个补丁不能在此切换")
            return@synchronized
        }
        val doc = manifestJson.parseToJsonElement(file.readText())
        val rows = manifestEntries(doc)
        var matched = false
        val updated = JsonArray(rows.map { row ->
            val entry = manifestJson.decodeFromJsonElement<PatchEntry>(row)
            if (id != null && id != entry.id) return@map row
            matched = true
            if (enabled && !entry.supported) throw IOException(entry.unsupportedReason ?: "当前不支持这个补丁")
            if (entry.enabled == enabled) row else JsonObject(row.jsonObject + ("enabled" to JsonPrimitive(enabled)))
        })
        if (id != null && !matched) throw IOException("找不到这个补丁")
        if (updated == rows) return@synchronized
        val result = if (doc is JsonObject) JsonObject(doc + ("patches" to updated)) else updated
        val tmp = File.createTempFile(".manifest-", ".tmp", file.parentFile)
        try {
            tmp.writeText(result.toString())
            replaceFile(tmp, file)
        } finally { tmp.delete() }
        log("已更新补丁选择：$root（未改写游戏文件）")
    }

    suspend fun importFolder(treeUri: Uri, onProgress: (ImportTaskState) -> Unit): GameProbeResult =
        importGame(treeUri, true, onProgress)

    suspend fun importArchive(uri: Uri, onProgress: (ImportTaskState) -> Unit): GameProbeResult =
        importGame(uri, false, onProgress)

    private suspend fun importGame(uri: Uri, folder: Boolean, notify: (ImportTaskState) -> Unit): GameProbeResult {
        val id = UUID.randomUUID().toString()
        var state = ImportTaskState(id, uri.lastPathSegment.orEmpty(), ImportStage.PREPARING, 0f, 0, 0)
        var installed: File? = null
        var committed = false
        fun emit(stage: ImportStage, message: String? = null, detail: String? = null) {
            state = state.copy(stage = stage, message = message, technicalDetail = detail,
                progress = if (stage == ImportStage.DONE) 1f else state.progress)
            notify(state)
        }
        try {
            val result = withContext(Dispatchers.IO) {
                val job = currentCoroutineContext()
                job.ensureActive()
                val treeId = if (folder) DocumentsContract.getTreeDocumentId(uri) else null
                val (name, length) = metadata(if (treeId == null) uri else DocumentsContract.buildDocumentUriUsingTree(uri, treeId))
                state = state.copy(fileName = name, totalBytes = if (folder) 0 else length)
                emit(ImportStage.PREPARING)
                if (!folder && !name.endsWith(".zip", true))
                    throw ImportException("请选择 ZIP 文件，或先解压后导入文件夹", "Unsupported archive: $name")

                val games = gamesDir
                val stage = child(games, ".staging-$id")
                if (!stage.mkdir()) throw IOException("Cannot create staging directory")
                try {
                    var done = 0L
                    var lastUpdate = 0L
                    fun progress(bytes: Long) {
                        job.ensureActive()
                        done += bytes
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastUpdate >= 150) {
                            val total = state.totalBytes
                            state = state.copy(processedBytes = done,
                                progress = if (total > 0) (done.toDouble() / total).toFloat().coerceIn(0f, 1f) else 0f)
                            emit(ImportStage.EXTRACTING)
                            lastUpdate = now
                        }
                    }
                    if (treeId != null) {
                        val files = listDocuments(uri, treeId, stage)
                        state = state.copy(totalBytes = if (files.any { it.size < 0 }) 0 else files.sumOf { it.size })
                        emit(ImportStage.EXTRACTING)
                        for (doc in files) {
                            job.ensureActive()
                            input(doc.uri).use { source -> writeNew(doc.dest, source, ::progress) }
                        }
                    } else {
                        emit(ImportStage.EXTRACTING)
                        input(uri).use { raw ->
                            // Denominator is the provider's ZIP length: count compressed input, not expanded output.
                            val counted = object : FilterInputStream(raw) {
                                override fun read(): Int = super.read().also { if (it >= 0) progress(1) }
                                override fun read(b: ByteArray, off: Int, len: Int): Int =
                                    super.read(b, off, len).also { if (it > 0) progress(it.toLong()) }
                            }
                            unzip(counted, stage) { job.ensureActive() }
                        }
                    }
                    job.ensureActive()
                    state = state.copy(processedBytes = done)
                    emit(ImportStage.PROBING)
                    val direct = NativeProbe.probe(stage).getOrThrow()
                    val source = if (direct.engine != "unknown") stage else {
                        val wrapper = stage.listFiles().orEmpty().singleOrNull { it.isDirectory && it.name != "__MACOSX" }
                        if (wrapper == null || NativeProbe.probe(wrapper).getOrThrow().engine == "unknown")
                            throw ImportException("没有找到可识别的游戏，请检查所选内容", "No engine detected in $name")
                        wrapper
                    }
                    job.ensureActive()
                    val destName = if (source != stage) source.name else if (folder) name else name.dropLast(4)
                    val dest = moveNew(source, games, cleanName(destName))
                    installed = dest
                    // Both the native id and cover cache key depend on the final canonical path.
                    NativeProbe.probe(dest, coverCacheDir = covers).getOrThrow().also {
                        if (it.engine == "unknown") throw IOException("Game no longer recognized at $dest")
                        job.ensureActive()
                    }
                } finally { stage.deleteRecursively() }
            }
            committed = true
            log("已导入 ${result.root}")
            emit(ImportStage.DONE)
            return result
        } catch (e: CancellationException) {
            log("已取消导入 ${state.fileName}")
            emit(ImportStage.CANCELLED, "导入已取消")
            throw e
        } catch (e: Exception) {
            val failure = e as? ImportException ?: ImportException("导入失败，请检查文件是否完整及存储空间是否充足", e.toString(), e)
            log("导入失败 ${state.fileName}：${failure.technicalDetail}")
            emit(ImportStage.FAILED, failure.userMessage, failure.technicalDetail)
            throw failure
        } finally {
            if (!committed) installed?.deleteRecursively()
        }
    }

    private data class SourceDocument(val uri: Uri, val dest: File, val size: Long)

    private suspend fun listDocuments(tree: Uri, rootId: String, stage: File): List<SourceDocument> {
        val job = currentCoroutineContext()
        val files = mutableListOf<SourceDocument>()
        val seen = mutableSetOf(rootId)
        val dirs = ArrayDeque<Pair<String, File>>()
        dirs.add(rootId to stage)
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE)
        while (dirs.isNotEmpty()) {
            job.ensureActive()
            val (id, parent) = dirs.removeFirst()
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id)
            val cursor = resolver.query(children, columns, null, null, null) ?: throw IOException("Cannot list $children")
            cursor.use {
                while (it.moveToNext()) {
                    job.ensureActive()
                    val childId = it.getString(0)
                    val name = it.getString(1)
                    if (name == null || '/' in name || sanitizeRelativeZipEntry(name) != name) throw IOException("Invalid file name: $name")
                    val dest = child(parent, name)
                    if (it.getString(2) == Document.MIME_TYPE_DIR) {
                        if (!seen.add(childId) || !dest.mkdir()) throw IOException("Duplicate folder: $name")
                        dirs.add(childId to dest)
                    } else {
                        files.add(SourceDocument(DocumentsContract.buildDocumentUriUsingTree(tree, childId), dest,
                            if (it.isNull(3)) -1 else it.getLong(3)))
                    }
                }
            }
        }
        return files
    }

    fun exportSaves(gameRoot: File, destUri: Uri): Int {
        // Finish reading the saves before opening the picked destination, which may be inside them.
        val tmp = File.createTempFile("saves-", ".zip", app.cacheDir)
        try {
            val count = tmp.outputStream().use { writeSaveBackup(gameRoot, it) }
            val stream = resolver.openOutputStream(destUri, "wt") ?: throw IOException("无法写入所选文件")
            stream.use { output -> tmp.inputStream().use { it.copyTo(output) } }
            log("已导出 $count 个存档文件：$gameRoot")
            return count
        } finally { tmp.delete() }
    }

    fun importSaves(gameRoot: File, srcUri: Uri): Int {
        val count = input(srcUri).use { stream ->
            restoreSaveBackup(gameRoot, stream) {
                when (NativeProbe.probe(gameRoot).getOrThrow().engine) {
                    "siglus" -> "savedata"
                    "reallive" -> "savedata_rs"
                    else -> saveDirs(gameRoot).singleOrNull()?.name ?: throw IOException("无法确定游戏的存档目录")
                }
            }
        }
        log("已恢复 $count 个存档文件：$gameRoot")
        return count
    }
}

internal fun writeSaveBackup(gameRoot: File, stream: OutputStream): Int {
    var count = 0
    ZipOutputStream(stream.buffered()).use { zip ->
        for (dir in saveDirs(gameRoot)) for (file in treeFiles(dir)) {
            zip.putNextEntry(ZipEntry(file.relativeTo(gameRoot).invariantSeparatorsPath))
            file.inputStream().use { it.copyTo(zip) }
            zip.closeEntry()
            count++
        }
    }
    if (count == 0) throw IOException("还没有可以导出的存档")
    return count
}

internal fun restoreSaveBackup(gameRoot: File, stream: InputStream, defaultDir: () -> String): Int {
    require(gameRoot.isDirectory)
    val tmp = Files.createTempDirectory(gameRoot.toPath(), ".restore-").toFile()
    var keepBackup = false
    try {
        val incoming = directory(File(tmp, "incoming"))
        unzip(stream, incoming) {}
        val files = treeFiles(incoming).toList()
        if (files.isEmpty()) throw IOException("备份中没有存档文件")
        val primary by lazy { defaultDir() }
        val changes = files.map { file ->
            val rel = file.relativeTo(incoming).invariantSeparatorsPath
            val first = rel.substringBefore('/')
            val target = if ('/' in rel) {
                if (first !in saveNames) throw IOException("备份中包含未知目录：$first")
                rel
            } else "$primary/$rel"
            file to child(gameRoot, target)
        }
        if (changes.map { it.second.canonicalFile }.distinct().size != changes.size)
            throw IOException("备份中包含重名存档")
        val undo = mutableListOf<Pair<File, File?>>()
        try {
            for ((file, target) in changes) {
                directory(target.parentFile!!)
                if (target.exists() && !target.isFile) throw IOException("存档路径已被目录占用：$target")
                val backup = if (target.exists()) File(tmp, "old-${undo.size}").also {
                    Files.move(target.toPath(), it.toPath())
                } else null
                undo.add(target to backup)
                Files.move(file.toPath(), target.toPath())
            }
        } catch (failure: Exception) {
            for ((dest, backup) in undo.asReversed()) try {
                if (backup == null) Files.deleteIfExists(dest.toPath()) else replaceFile(backup, dest)
            } catch (rollback: Exception) {
                keepBackup = true
                failure.addSuppressed(rollback)
            }
            if (keepBackup) throw IOException("存档恢复中断，原文件备份保留在 $tmp", failure)
            throw failure
        }
        return changes.size
    } finally {
        // Successful replacements leave backups here; failed rollback must retain them.
        if (!keepBackup) tmp.deleteRecursively()
    }
}

private fun replaceFile(source: File, dest: File) {
    try {
        Files.move(source.toPath(), dest.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
        Files.move(source.toPath(), dest.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }
}

private fun writeNew(file: File, input: InputStream, onBytes: (Long) -> Unit) {
    directory(file.parentFile!!)
    if (!file.createNewFile()) throw IOException("Duplicate file: $file")
    file.outputStream().buffered().use { output ->
        val buf = ByteArray(32 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            output.write(buf, 0, n)
            onBytes(n.toLong())
        }
    }
}

private fun unzip(input: InputStream, root: File, check: () -> Unit) {
    ZipInputStream(input.buffered()).use { zip ->
        while (true) {
            check()
            val entry = zip.nextEntry ?: break
            if (entry.isDirectory && entry.name.trimEnd('/') in setOf("", ".")) {
                zip.closeEntry()
                continue
            }
            val file = child(root, entry.name)
            if (entry.isDirectory) directory(file) else writeNew(file, zip) { check() }
            zip.closeEntry()
        }
    }
}
