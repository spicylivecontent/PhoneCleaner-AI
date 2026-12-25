package com.phonecleaner.ai.files

import android.app.Application
import android.media.MediaScannerConnection
import android.os.Environment
import com.phonecleaner.ai.R
import com.phonecleaner.ai.data.AppDao
import com.phonecleaner.ai.data.LogEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Something waiting for the user's yes. Nothing is moved or deleted without one. */
sealed interface FileAsk {
    data class Trash(val items: List<FileItem>) : FileAsk
    data class Sort(val moves: List<Move>) : FileAsk
    data class Empty(val entries: List<TrashEntry>) : FileAsk
    data class UndoSort(val moves: List<Move>) : FileAsk
    /** Sends small versions of these files to Claude. */
    data class Advise(val items: List<FileItem>) : FileAsk
}

/** State and actions for the file screens. Works entirely on the phone; nothing is sent anywhere. */
class FileCenter(private val app: Application, private val scope: CoroutineScope, private val dao: AppDao, root: File = Environment.getExternalStorageDirectory(),
    /** Null when there is no API key. */
    private val advisor: suspend () -> Pair<FileAdvisor, com.phonecleaner.ai.ai.ClaudeModel>? = { null }) {
    private val kit = FileKit(root, app.filesDir)

    val access = MutableStateFlow(false)
    val report = MutableStateFlow<FileReport?>(null)
    val busy = MutableStateFlow(false)
    val found = MutableStateFlow(0)
    val selected = MutableStateFlow<Set<String>>(emptySet())
    val trash = MutableStateFlow<List<TrashEntry>>(emptyList())
    val sorted = MutableStateFlow<List<Move>>(emptyList())
    val ask = MutableStateFlow<FileAsk?>(null)
    val message = MutableStateFlow<String?>(null)

    /** What the last yes put in the trash, so that it can be taken back at once. */
    val undo = MutableStateFlow<Set<String>>(emptySet())

    /** What Claude thinks about files it has been shown, by path. */
    val opinions = MutableStateFlow<Map<String, Opinion>>(emptyMap())
    private var job: Job? = null

    @androidx.annotation.VisibleForTesting
    var testAccess = false

    fun refresh() {
        // Throws when the storage is not ready, for example right after a restart.
        access.value = testAccess || runCatching { Environment.isExternalStorageManager() }.getOrDefault(false)
        if (access.value && !busy.value) scope.launch(Dispatchers.IO) { reload() }
    }

    private fun run(block: suspend CoroutineScope.() -> Unit) {
        if (busy.value) return
        busy.value = true
        job = scope.launch(Dispatchers.IO) {
            try {
                block()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (t: Throwable) {
                message.value = app.getString(R.string.error_fmt, t.message ?: t.javaClass.simpleName)
            } finally {
                busy.value = false
            }
        }
    }

    fun scan() {
        if (!access.value) return
        found.value = 0
        message.value = null
        undo.value = emptySet()
        run {
            report.value = kit.scan({ found.value = it }) { ensureActive() }
            selected.value = emptySet()
        }
    }

    fun cancel() {
        job?.cancel()
    }

    fun toggle(path: String) {
        selected.value = if (path in selected.value) selected.value - path else selected.value + path
    }

    /** Compares all pictures. Local; can take a few minutes with thousands of them. */
    fun findSimilar() {
        val r = report.value ?: return
        found.value = 0
        message.value = null
        run {
            val prints = ArrayList<Pair<FileItem, Long>>()
            r.of(FileKind.IMAGE).forEachIndexed { i, f ->
                ensureActive()
                Previews.fingerprint(f.path)?.let { prints += f to it }
                if (i % 20 == 0) found.value = i
            }
            val groups = Similar.group(prints)
            report.value = report.value?.copy(similar = groups)
            if (groups.isEmpty()) message.value = app.getString(R.string.files_no_similar)
        }
    }

    /** Asks before anything is sent. Takes the files Claude has not seen yet, a limited number at a time. */
    fun askAdvise(items: List<FileItem>) {
        val next = items.filter { FileAdvisor.maySend(it) && it.path !in opinions.value }.take(FileAdvisor.MAX_FILES)
        if (next.isEmpty()) message.value = app.getString(R.string.files_advice_none) else ask.value = FileAsk.Advise(next)
    }

    /** Ticks what Claude thinks can go. Only marks, like the other choices. */
    fun selectAdvised(items: List<FileItem>) {
        selected.value = items.filter { opinions.value[it.path]?.advice == Advice.PROBABLY_TRASH }.map { it.path }.toSet()
    }

    /** Ticks every copy except the one to keep. Only marks: throwing away is a separate step with its own question. */
    fun selectCopies(similar: Boolean = false) {
        selected.value = report.value?.let { if (similar) it.similar else it.duplicates }.orEmpty().flatMap { it.drop(1) }.map { it.path }.toSet()
    }

    /** Ticks all of these, or none when all are ticked already. */
    fun selectAll(items: List<FileItem>) {
        val paths = items.map { it.path }.toSet()
        selected.value = if (selected.value.containsAll(paths)) selected.value - paths else selected.value + paths
    }

    fun selectNone() {
        selected.value = emptySet()
    }

    fun askTrash() {
        val items = report.value?.files.orEmpty().filter { it.path in selected.value }
        if (items.isNotEmpty()) ask.value = FileAsk.Trash(items)
    }

    fun names() = FolderNames(
        app.getString(R.string.folder_receipts), app.getString(R.string.folder_contracts), "PDF", app.getString(R.string.folder_text),
        app.getString(R.string.folder_sheets), app.getString(R.string.folder_slides), app.getString(R.string.folder_books),
        app.getString(R.string.folder_apps), app.getString(R.string.folder_archives), app.getString(R.string.folder_downloads),
        app.getString(R.string.folder_health), app.getString(R.string.folder_work), app.getString(R.string.folder_travel), app.getString(R.string.folder_manuals), app.getString(R.string.folder_identity),
    )

    fun askSort(camera: Boolean) {
        val r = report.value ?: return
        message.value = null
        run {
            val moves = kit.planSort(r, names(), camera, opinions.value)
            if (moves.isEmpty()) message.value = app.getString(R.string.files_nothing_to_sort) else ask.value = FileAsk.Sort(moves)
        }
    }

    fun askUndoSort() {
        if (sorted.value.isNotEmpty()) ask.value = FileAsk.UndoSort(sorted.value)
    }

    fun askEmpty() {
        if (trash.value.isNotEmpty()) ask.value = FileAsk.Empty(trash.value)
    }

    fun no() {
        ask.value = null
    }

    private suspend fun log(text: String) =
        dao.insertLog(LogEntity(time = System.currentTimeMillis(), command = "#", result = text, ok = true))

    /** Lets the gallery and other apps know what has moved. */
    private fun announce(paths: List<String>) {
        if (paths.isNotEmpty()) MediaScannerConnection.scanFile(app, paths.toTypedArray(), null, null)
    }

    private fun reload() {
        trash.value = kit.trashContents()
        sorted.value = kit.lastSort()
    }

    /** The user said yes to exactly what [ask] showed. */
    fun yes() {
        val what = ask.value ?: return
        if (busy.value) return
        ask.value = null
        run {
            when (what) {
                is FileAsk.Advise -> {
                    val (claude, model) = advisor() ?: throw IllegalStateException(app.getString(R.string.research_need_key))
                    var cost = 0.0
                    var seen = 0
                    found.value = 0
                    try {
                        for (batch in what.items.chunked(FileAdvisor.BATCH)) {
                            ensureActive()
                            val (answers, usage) = claude.ask(batch.map { Previews.of(it) })
                            opinions.value = opinions.value + answers
                            cost += usage.costUsd(model)
                            seen += batch.size
                            found.value = seen
                        }
                    } catch (e: com.phonecleaner.ai.ai.ClaudeException) {
                        cost += e.usage.costUsd(model)
                        throw e
                    } finally {
                        val text = app.getString(R.string.files_advised, seen, String.format(java.util.Locale.US, "$%.2f", cost))
                        if (seen > 0) message.value = text
                        kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { log(text) }
                    }
                }
                is FileAsk.Trash -> {
                    val before = kit.trashContents().map { it.id }.toSet()
                    val gone = kit.trash(what.items, report.value?.duplicates.orEmpty())
                    val paths = gone.map { it.path }.toSet()
                    forget(paths)
                    selected.value = selected.value - paths
                    announce(paths.toList())
                    undo.value = kit.trashContents().map { it.id }.toSet() - before
                    message.value = app.getString(R.string.files_trashed, gone.size, what.items.size)
                    log(message.value + "\n" + gone.take(50).joinToString("\n") { it.path })
                }
                is FileAsk.Sort -> {
                    val done = kit.sort(what.moves)
                    announce(done.flatMap { listOf(it.from, it.to) })
                    message.value = app.getString(R.string.files_sorted, done.size, what.moves.size)
                    log(message.value.orEmpty())
                    report.value = kit.scan({ found.value = it }) { ensureActive() }
                    selected.value = emptySet()
                }
                is FileAsk.UndoSort -> {
                    val back = kit.undoSort()
                    announce(back.flatMap { listOf(it.from, it.to) })
                    message.value = app.getString(R.string.files_unsorted, back.size)
                    log(message.value.orEmpty())
                    report.value = kit.scan({ found.value = it }) { ensureActive() }
                    selected.value = emptySet()
                }
                is FileAsk.Empty -> {
                    undo.value = emptySet()
                    val n = kit.emptyTrash(what.entries.map { it.id }.toSet())
                    message.value = app.getString(R.string.files_emptied, n)
                    log(message.value.orEmpty())
                }
            }
            withContext(Dispatchers.IO) { reload() }
        }
    }

    /** Putting files back removes nothing, so it needs no question. */
    fun restore(ids: Set<String>) = run {
        val back = kit.restore(ids)
        announce(back)
        undo.value = undo.value - ids
        message.value = app.getString(R.string.files_restored, back.size)
        log(message.value.orEmpty())
        reload()
        selected.value = emptySet()
        // What came back should be in the lists again.
        if (report.value != null) report.value = kit.scan({ found.value = it }) { ensureActive() }
    }

    private fun forget(paths: Set<String>) {
        val r = report.value ?: return
        fun List<FileItem>.left() = filter { it.path !in paths }
        report.value = FileReport(r.files.left(), r.duplicates.map { it.left() }.filter { it.size > 1 }, r.large.left(), r.screenshots.left(), r.oldDownloads.left(), r.apks.left(),
            r.similar.map { it.left() }.filter { it.size > 1 })
    }
}
