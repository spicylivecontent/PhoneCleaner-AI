package com.phonecleaner.ai.files

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class FileKind { IMAGE, VIDEO, AUDIO, DOCUMENT, APK, OTHER }

data class FileItem(val path: String, val size: Long, val modified: Long, val kind: FileKind) {
    val name get() = path.substringAfterLast('/')
}

data class FileReport(
    val files: List<FileItem>,
    /** Files with exactly the same content. The first in each group is the one to keep. */
    val duplicates: List<List<FileItem>>,
    val large: List<FileItem>,
    val screenshots: List<FileItem>,
    val oldDownloads: List<FileItem>,
    val apks: List<FileItem>,
    /** Pictures of the same subject, best guess first. Filled in only when the user asks. */
    val similar: List<List<FileItem>> = emptyList(),
) {
    fun of(kind: FileKind) = files.filter { it.kind == kind }
    /** Space that extra copies take up. */
    val duplicateBytes get() = duplicates.sumOf { g -> g.drop(1).sumOf { it.size } }
}

data class Move(val from: String, val to: String)

data class TrashEntry(val id: String, val original: String, val size: Long, val time: Long, val kind: FileKind) {
    val name get() = original.substringAfterLast('/')
}

/** Folder names in the user's language. */
data class FolderNames(
    val receipts: String, val contracts: String, val pdf: String, val text: String, val sheets: String, val slides: String,
    val books: String, val apps: String, val archives: String, val downloads: String,
    val health: String = "Health", val work: String = "Work and school", val travel: String = "Travel", val manuals: String = "Manuals", val identity: String = "Identity",
)

/**
 * Finds, sorts and throws away files in the phone's shared storage.
 *
 * Fixed rules: nothing is ever overwritten; "throw away" only moves to the app's
 * own trash, from which everything can be put back; permanent deletion happens
 * only for entries in that trash, and only when [emptyTrash] is called with them;
 * the last copy of a duplicated file cannot be thrown away as a duplicate.
 */
class FileKit(sharedStorage: File, private val stateDir: File, private val clock: () -> Long = System::currentTimeMillis) {
    private val root = sharedStorage.canonicalFile
    private val rootPath = root.path
    private val bin = File(root, TRASH_DIR)
    private val index = File(bin, "index.json")
    private val sortLog = File(stateDir, "sorted.json")

    // ---- Looking ----

    fun scan(onProgress: (Int) -> Unit = {}, checkCancelled: () -> Unit = {}): FileReport {
        val all = ArrayList<FileItem>()
        fun walk(dir: File, depth: Int) {
            if (depth > 20 || all.size >= MAX_FILES) return
            checkCancelled()
            for (f in dir.listFiles().orEmpty()) {
                if (f.name.startsWith(".") || Files.isSymbolicLink(f.toPath())) continue
                if (f.isDirectory) {
                    if (skipped(f)) continue
                    walk(f, depth + 1)
                } else if (f.isFile && f.length() > 0) {
                    all += item(f)
                    if (all.size % 200 == 0) onProgress(all.size)
                }
            }
        }
        walk(root, 0)
        onProgress(all.size)
        val now = clock()
        val download = "$rootPath/Download/"
        return FileReport(
            files = all,
            duplicates = duplicates(all, checkCancelled),
            large = all.filter { it.size >= LARGE }.sortedByDescending { it.size },
            screenshots = all.filter { it.kind == FileKind.IMAGE && it.path.contains("/screenshots/", true) && it.modified < now - 60 * DAY }.sortedBy { it.modified },
            oldDownloads = all.filter { it.path.startsWith(download) && it.modified < now - 180 * DAY }.sortedByDescending { it.size },
            apks = all.filter { it.kind == FileKind.APK }.sortedByDescending { it.size },
        )
    }

    /** Other apps' private data, and this app's own trash. */
    private fun skipped(dir: File): Boolean {
        val rel = dir.path.removePrefix(root.path).trim('/')
        return rel == TRASH_DIR || rel == "Android/data" || rel == "Android/obb"
    }

    private fun item(f: File) = FileItem(f.path, f.length(), f.lastModified(), kindOf(f.name))

    private fun duplicates(all: List<FileItem>, checkCancelled: () -> Unit): List<List<FileItem>> =
        all.filter { it.size >= 4096 }.groupBy { it.size }.values.filter { it.size > 1 }
            // Cheap comparison first; the whole file is only read when the ends already match.
            .flatMap { g -> g.groupBy { checkCancelled(); hash(File(it.path), ends = true) }.filterKeys { it != null }.values.filter { it.size > 1 } }
            .flatMap { g -> g.groupBy { checkCancelled(); hash(File(it.path), ends = false) }.filterKeys { it != null }.values.filter { it.size > 1 } }
            .map { g -> g.sortedWith(compareBy({ keepRank(it) }, { it.modified }, { it.path.length })) }
            .sortedByDescending { it.first().size * (it.size - 1) }

    /** Which copy is the natural one to keep: the camera's, then the user's own folders, last downloads and chat copies. */
    private fun keepRank(f: FileItem) = when {
        f.path.contains("/DCIM/Camera/", true) -> 0
        f.path.contains("/Android/media/", true) -> 3
        f.path.contains("/Download/", true) -> 2
        else -> 1
    }

    private fun hash(f: File, ends: Boolean): String? = runCatching {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(if (ends) 32 * 1024 else 256 * 1024)
        if (ends) RandomAccessFile(f, "r").use { r ->
            var n = r.read(buf)
            if (n > 0) md.update(buf, 0, n)
            r.seek(maxOf(0L, r.length() - buf.size))
            n = r.read(buf)
            if (n > 0) md.update(buf, 0, n)
        } else f.inputStream().use { s ->
            while (true) {
                val n = s.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        md.digest().joinToString("") { "%02x".format(it) }
    }.getOrNull()

    // ---- Sorting ----

    /**
     * Tidies loose files in Download, Documents and the top level into folders. Folders the
     * user has made are left alone. With [camera], the camera's pictures and
     * videos also go into one folder per month.
     */
    fun planSort(report: FileReport, names: FolderNames, camera: Boolean, opinions: Map<String, Opinion> = emptyMap()): List<Move> {
        val now = clock()
        val taken = HashSet<String>()
        val moves = ArrayList<Move>()
        for (f in report.files) {
            val dir = f.path.substringBeforeLast('/')
            val ext = f.name.substringAfterLast('.', "").lowercase()
            // Still being downloaded or written.
            if (ext in setOf("crdownload", "part", "tmp", "download", "opdownload") || f.modified > now - 3_600_000L) continue
            val target = when (dir) {
                root.path, "${root.path}/Download", "${root.path}/Documents" -> byTopic(f, opinions[f.path], names) ?: folderFor(f, names)
                "${root.path}/DCIM/Camera" -> if (camera && (f.kind == FileKind.IMAGE || f.kind == FileKind.VIDEO)) "DCIM/Camera/" + month(f.modified) else null
                else -> null
            } ?: continue
            val to = free(File(root, "$target/${f.name}"), taken)
            taken += to.path
            moves += Move(f.path, to.path)
        }
        return moves
    }

    private fun month(t: Long) = SimpleDateFormat("yyyy-MM", Locale.US).format(Date(t))

    /** Claude's opinion only chooses among the app's own folders, and only for documents. */
    private fun byTopic(f: FileItem, o: Opinion?, n: FolderNames): String? {
        if (o == null || f.kind != FileKind.DOCUMENT) return null
        return "Documents/" + when (o.topic) {
            Topic.RECEIPT -> n.receipts
            Topic.CONTRACT -> n.contracts
            Topic.HEALTH -> n.health
            Topic.WORK_SCHOOL -> n.work
            Topic.TRAVEL -> n.travel
            Topic.MANUAL -> n.manuals
            Topic.IDENTITY -> n.identity
            else -> return null
        }
    }

    private fun folderFor(f: FileItem, n: FolderNames): String? {
        val ext = f.name.substringAfterLast('.', "").lowercase()
        return when (f.kind) {
            FileKind.IMAGE -> "Pictures/${n.downloads}"
            FileKind.VIDEO -> "Movies/${n.downloads}"
            FileKind.AUDIO -> "Music/${n.downloads}"
            FileKind.APK -> "Download/${n.apps}"
            FileKind.DOCUMENT -> "Documents/" + when {
                RECEIPT.containsMatchIn(f.name) -> n.receipts
                CONTRACT.containsMatchIn(f.name) -> n.contracts
                ext == "pdf" -> n.pdf
                ext in setOf("xls", "xlsx", "ods", "csv") -> n.sheets
                ext in setOf("ppt", "pptx", "odp") -> n.slides
                ext in setOf("epub", "mobi") -> n.books
                else -> n.text
            }
            FileKind.OTHER -> if (ext in setOf("zip", "rar", "7z", "tar", "gz")) "Download/${n.archives}" else null
        }
    }

    /** A name that is not in use, so nothing can be overwritten. */
    private fun free(wanted: File, taken: Set<String> = emptySet()): File {
        if (!wanted.exists() && wanted.path !in taken) return wanted
        val base = wanted.name.substringBeforeLast('.')
        val ext = wanted.name.substringAfterLast('.', "").let { if (it.isEmpty() || base.isEmpty()) "" else ".$it" }
        val stem = if (ext.isEmpty()) wanted.name else base
        for (i in 2..9999) {
            val f = File(wanted.parentFile, "$stem ($i)$ext")
            if (!f.exists() && f.path !in taken) return f
        }
        throw IllegalStateException("no free name for ${wanted.name}")
    }

    /** Only inside shared storage, and never into or out of other apps' private data. */
    private fun allowed(f: File): Boolean {
        val p = f.canonicalPath
        return p.startsWith("$rootPath/") && !p.startsWith("$rootPath/Android/data/") && !p.startsWith("$rootPath/Android/obb/")
    }

    private fun move(from: File, to: File): Boolean = runCatching {
        if (!allowed(from) || !allowed(to) || !from.isFile) return false
        to.parentFile?.mkdirs()
        // Without REPLACE_EXISTING this fails instead of overwriting.
        Files.move(from.toPath(), to.toPath())
        true
    }.getOrDefault(false)

    /** Carries out a sorting plan. The list of moves is saved first, so it can be undone even after a crash. */
    fun sort(plan: List<Move>): List<Move> {
        save(sortLog, JSONArray().also { a -> plan.forEach { a.put(JSONObject().put("from", it.from).put("to", it.to)) } })
        val done = plan.filter { move(File(it.from), File(it.to)) }
        save(sortLog, JSONArray().also { a -> done.forEach { a.put(JSONObject().put("from", it.from).put("to", it.to)) } })
        return done
    }

    fun lastSort(): List<Move> = readArray(sortLog).map { Move(it.getString("from"), it.getString("to")) }.filter { File(it.to).isFile && !File(it.from).exists() }

    /** Puts back the files of the latest sorting. Returns the moves that were made. */
    fun undoSort(): List<Move> {
        val back = lastSort().map { Move(it.to, it.from) }.filter { move(File(it.from), File(it.to)) }
        if (lastSort().isEmpty()) sortLog.delete()
        return back
    }

    // ---- Throwing away ----

    /**
     * Moves files to the trash. A file that has changed since it was shown is left
     * alone, and so is the last remaining copy in a group of duplicates.
     */
    fun trash(items: List<FileItem>, duplicateGroups: List<List<FileItem>> = emptyList()): List<FileItem> {
        val leaving = items.map { it.path }.toMutableSet()
        for (g in duplicateGroups) {
            val stays = g.any { it.path !in leaving && File(it.path).let { f -> f.isFile && f.length() == it.size } }
            if (!stays) g.firstOrNull { it.path in leaving }?.let { leaving -= it.path }
        }
        val todo = items.distinctBy { it.path }.filter { i ->
            val f = File(i.path)
            i.path in leaving && allowed(f) && !f.canonicalPath.startsWith("${bin.canonicalPath}/") && f.isFile && f.length() == i.size && f.lastModified() == i.modified
        }
        if (todo.isEmpty()) return emptyList()
        bin.mkdirs()
        // Keeps the trash out of the gallery.
        File(bin, ".nomedia").createNewFile()
        val now = clock()
        val old = trashContents()
        val new = todo.mapIndexed { i, f -> TrashEntry("$now-$i", f.path, f.size, now, f.kind) }
        // The list is written before anything moves: a crash can never leave a file nobody knows the origin of.
        saveTrash(old + new)
        val moved = todo.zip(new).filter { (f, e) -> move(File(f.path), File(bin, e.id)) }
        saveTrash(old + moved.map { it.second })
        return moved.map { it.first }
    }

    fun trashContents(): List<TrashEntry> = readArray(index).map {
        TrashEntry(it.getString("id"), it.getString("original"), it.getLong("size"), it.getLong("time"), runCatching { FileKind.valueOf(it.getString("kind")) }.getOrDefault(FileKind.OTHER))
    }.filter { VALID_ID.matches(it.id) && File(bin, it.id).isFile }

    /** Puts files back where they were (under a new name if that place is taken). Returns where they ended up. */
    fun restore(ids: Set<String>): List<String> {
        val all = trashContents()
        val back = all.filter { it.id in ids }.mapNotNull { e ->
            val to = runCatching { free(File(e.original)) }.getOrNull()
            if (to != null && move(File(bin, e.id), to)) e to to.path else null
        }
        saveTrash(all - back.map { it.first }.toSet())
        return back.map { it.second }
    }

    /** Deletes for good. Only what is in the trash, and only the given entries. */
    fun emptyTrash(ids: Set<String>): Int {
        val all = trashContents()
        val gone = all.filter { it.id in ids && File(bin, it.id).delete() }
        saveTrash(all - gone.toSet())
        return gone.size
    }

    private fun saveTrash(entries: List<TrashEntry>) = save(index, JSONArray().also { a ->
        entries.forEach { a.put(JSONObject().put("id", it.id).put("original", it.original).put("size", it.size).put("time", it.time).put("kind", it.kind.name)) }
    })

    private fun save(f: File, a: JSONArray) {
        f.parentFile?.mkdirs()
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(a.toString())
        if (!tmp.renameTo(f)) {
            f.writeText(a.toString())
            tmp.delete()
        }
    }

    private fun readArray(f: File): List<JSONObject> = runCatching {
        val a = JSONArray(f.readText())
        List(a.length()) { a.getJSONObject(it) }
    }.getOrDefault(emptyList())

    companion object {
        const val TRASH_DIR = "PhoneCleaner Trash"
        const val LARGE = 100L * 1024 * 1024
        const val MAX_FILES = 200_000
        private const val DAY = 86_400_000L
        private val VALID_ID = Regex("^\\d+-\\d+$")
        private val RECEIPT = Regex("kvitto|kvitton|faktura|receipt|invoice|orderbekr", RegexOption.IGNORE_CASE)
        private val CONTRACT = Regex("avtal|kontrakt|contract|agreement|hyres|försäkring|forsakring|insurance", RegexOption.IGNORE_CASE)

        fun kindOf(name: String): FileKind = when (name.substringAfterLast('.', "").lowercase()) {
            "jpg", "jpeg", "png", "gif", "webp", "heic", "heif", "bmp", "dng", "avif" -> FileKind.IMAGE
            "mp4", "mkv", "mov", "avi", "webm", "3gp", "m4v", "mpg", "mpeg", "ts" -> FileKind.VIDEO
            "mp3", "m4a", "aac", "ogg", "opus", "wav", "flac", "amr" -> FileKind.AUDIO
            "pdf", "doc", "docx", "odt", "rtf", "txt", "md", "xls", "xlsx", "ods", "csv", "ppt", "pptx", "odp", "epub", "mobi", "pages", "numbers" -> FileKind.DOCUMENT
            "apk", "apks", "xapk", "apkm" -> FileKind.APK
            else -> FileKind.OTHER
        }
    }
}
