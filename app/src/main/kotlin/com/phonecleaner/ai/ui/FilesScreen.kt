package com.phonecleaner.ai.ui

import android.content.Intent
import android.graphics.Bitmap
import android.media.ThumbnailUtils
import android.net.Uri
import android.provider.Settings
import android.util.Size
import android.webkit.MimeTypeMap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.phonecleaner.ai.MainViewModel
import com.phonecleaner.ai.R
import com.phonecleaner.ai.files.Advice
import com.phonecleaner.ai.files.FileAsk
import com.phonecleaner.ai.files.FileItem
import com.phonecleaner.ai.files.FileKind
import com.phonecleaner.ai.files.FileReport
import com.phonecleaner.ai.files.Opinion
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class Pile(val title: Int) {
    DUPLICATES(R.string.pile_duplicates), SIMILAR(R.string.pile_similar), LARGE(R.string.pile_large), SCREENSHOTS(R.string.pile_screenshots), DOWNLOADS(R.string.pile_downloads), APKS(R.string.pile_apks),
    IMAGES(R.string.pile_images), VIDEOS(R.string.pile_videos), DOCUMENTS(R.string.pile_documents);

    fun of(r: FileReport): List<FileItem> = when (this) {
        DUPLICATES -> r.duplicates.flatten()
        SIMILAR -> r.similar.flatten()
        LARGE -> r.large
        SCREENSHOTS -> r.screenshots
        DOWNLOADS -> r.oldDownloads
        APKS -> r.apks
        IMAGES -> r.of(FileKind.IMAGE).sortedByDescending { it.size }
        VIDEOS -> r.of(FileKind.VIDEO).sortedByDescending { it.size }
        DOCUMENTS -> r.of(FileKind.DOCUMENT).sortedByDescending { it.size }
    }
}

/** Find, sort and clean files. Everything stays on the phone. */
@Composable
fun FilesScreen(vm: MainViewModel) {
    val f = vm.files
    val access by f.access.collectAsStateWithLifecycle()
    val report by f.report.collectAsStateWithLifecycle()
    val busy by f.busy.collectAsStateWithLifecycle()
    val found by f.found.collectAsStateWithLifecycle()
    val selected by f.selected.collectAsStateWithLifecycle()
    val trash by f.trash.collectAsStateWithLifecycle()
    val sorted by f.sorted.collectAsStateWithLifecycle()
    val hasKey by vm.hasApiKey.collectAsStateWithLifecycle()
    val message by f.message.collectAsStateWithLifecycle()
    var pileName by rememberSaveable { mutableStateOf<String?>(null) }
    var camera by rememberSaveable { mutableStateOf(false) }
    val ctx = LocalContext.current
    LifecycleResumeEffect(Unit) {
        f.refresh()
        onPauseOrDispose { }
    }
    FileQuestion(vm)
    val r = report
    val pile = pileName?.let { runCatching { Pile.valueOf(it) }.getOrNull() }
    if (pile != null && r != null) {
        BackHandler { pileName = null }
        PileList(vm, pile, r, selected)
        return
    }

    Page {
        BodyText(stringResource(R.string.files_intro))
        if (!access) {
            Section(stringResource(R.string.files_access_title)) {
                BodyText(stringResource(R.string.files_access_info))
                MainButton(stringResource(R.string.files_access_button), {
                    val own = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${ctx.packageName}"))
                    runCatching { ctx.startActivity(own) }.onFailure {
                        runCatching { ctx.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
                    }
                }, Modifier.fillMaxWidth().padding(top = 12.dp))
            }
            return@Page
        }
        if (busy) Sign(stringResource(R.string.files_working, found)) { SignProgress() }
        else if (r == null) MainButton(stringResource(R.string.files_scan), { f.scan() }, Modifier.fillMaxWidth().padding(top = 16.dp))
        else Buttons { SideButton(stringResource(R.string.scan_again), { f.scan() }) }
        message?.let { Text(it, Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleSmall, color = look.line) }

        if (r != null) {
            Section(stringResource(R.string.files_clean)) {
                if (r.duplicates.isNotEmpty()) BodyText(stringResource(R.string.files_duplicates_info, formatBytes(r.duplicateBytes)))
                Pile.entries.forEach { p ->
                    val list = p.of(r)
                    LineRow(stringResource(p.title), "${list.size} · " + formatBytes(list.sumOf { it.size }), enabled = list.isNotEmpty() && !busy) { pileName = p.name }
                }
                Buttons { SideButton(stringResource(R.string.files_find_similar), { f.findSimilar() }, enabled = !busy && r.of(FileKind.IMAGE).size > 1) }
            }
            Section(stringResource(R.string.files_claude)) {
                BodyText(stringResource(R.string.files_claude_info))
                val docs = r.of(FileKind.DOCUMENT).filter { it.path.substringBeforeLast('/').substringAfterLast('/') in setOf("Download", "Documents", "0") }
                Buttons { SideButton(stringResource(R.string.files_claude_docs, docs.size), { f.askAdvise(docs) }, enabled = !busy && hasKey && docs.isNotEmpty()) }
            }
            Section(stringResource(R.string.files_sort)) {
                BodyText(stringResource(R.string.files_sort_info))
                CheckRow(stringResource(R.string.files_sort_camera), camera, Modifier.padding(top = 8.dp)) { camera = it }
                MainButton(stringResource(R.string.files_sort_button), { f.askSort(camera) }, Modifier.fillMaxWidth().padding(top = 12.dp), !busy)
            }
        }
        if (sorted.isNotEmpty()) Buttons { SideButton(stringResource(R.string.files_undo_sort, sorted.size), { f.askUndoSort() }, enabled = !busy) }
        Section(stringResource(R.string.files_trash, trash.size)) {
            BodyText(if (trash.isEmpty()) stringResource(R.string.files_trash_empty) else stringResource(R.string.files_trash_info, formatBytes(trash.sumOf { it.size })))
            trash.sortedByDescending { it.time }.take(100).forEach { e ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(e.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                        SmallText(formatBytes(e.size))
                    }
                    LinkButton(stringResource(R.string.restore_one), { f.restore(setOf(e.id)) }, enabled = !busy)
                }
            }
            if (trash.isNotEmpty()) Buttons {
                SideButton(stringResource(R.string.files_restore_all), { f.restore(trash.map { it.id }.toSet()) }, enabled = !busy)
                SideButton(stringResource(R.string.files_empty_trash), { f.askEmpty() }, enabled = !busy)
            }
        }
    }
}

@Composable
private fun PileList(vm: MainViewModel, pile: Pile, r: FileReport, selected: Set<String>) {
    val f = vm.files
    val list = pile.of(r)
    // In the duplicates list: the copy the app suggests keeping.
    val keep = when (pile) {
        Pile.DUPLICATES -> r.duplicates.map { it.first().path }.toSet()
        Pile.SIMILAR -> r.similar.map { it.first().path }.toSet()
        else -> emptySet()
    }
    val opinions by f.opinions.collectAsStateWithLifecycle()
    val busy by f.busy.collectAsStateWithLifecycle()
    val found by f.found.collectAsStateWithLifecycle()
    val message by f.message.collectAsStateWithLifecycle()
    val hasKey by vm.hasApiKey.collectAsStateWithLifecycle()
    val chosen = r.files.filter { it.path in selected }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = Measure.edge)) {
            Text(stringResource(pile.title), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            Buttons {
                SideButton(stringResource(R.string.files_ask_claude), { f.askAdvise(list) }, enabled = !busy && hasKey)
                if (pile == Pile.DUPLICATES || pile == Pile.SIMILAR) SideButton(stringResource(R.string.files_select_copies), { f.selectCopies(similar = pile == Pile.SIMILAR) })
                if (list.any { opinions[it.path]?.advice == Advice.PROBABLY_TRASH }) SideButton(stringResource(R.string.files_select_advised), { f.selectAdvised(list) })
                if (selected.isNotEmpty()) LinkButton(stringResource(R.string.files_select_none), { f.selectNone() })
            }
            if (busy) {
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 12.dp), trackColor = look.hairline)
                SmallText(stringResource(R.string.files_working, found))
            }
            message?.let { SmallText(it, Modifier.padding(top = 6.dp), look.line) }
        }
        LazyColumn(Modifier.weight(1f).padding(top = 8.dp)) {
            items(list, key = { it.path }) { item ->
                FileRow(item, item.path in selected, keep = item.path in keep, opinion = opinions[item.path]) { f.toggle(item.path) }
                HorizontalDivider(Modifier.padding(start = 56.dp, end = Measure.edge))
            }
        }
        Bottom {
            MainButton(
                stringResource(R.string.files_trash_selected, chosen.size, formatBytes(chosen.sumOf { it.size })), { f.askTrash() }, Modifier.fillMaxWidth(), chosen.isNotEmpty(),
            )
        }
    }
}

@Composable
private fun FileRow(item: FileItem, checked: Boolean, keep: Boolean, opinion: Opinion?, onToggle: () -> Unit) {
    val ctx = LocalContext.current
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = Measure.edge), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onCheckedChange = { onToggle() })
        Row(Modifier.weight(1f).clickable { open(ctx, item) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Thumb(item)
            Column(Modifier.padding(start = 10.dp)) {
                Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                SmallText("${formatBytes(item.size)} · ${formatDate(item.modified)} · ${item.path.substringBeforeLast('/').substringAfter("/0/")}")
                if (opinion != null) SmallText(
                    "Claude: " + stringResource(
                        when (opinion.advice) {
                            Advice.KEEP -> R.string.advice_keep
                            Advice.PROBABLY_TRASH -> R.string.advice_trash
                            Advice.UNSURE -> R.string.advice_unsure
                        }
                    ) + (if (opinion.reason.isBlank()) "" else " · " + opinion.reason),
                    color = look.text,
                )
                if (keep) SmallText(stringResource(R.string.files_keep), color = look.line)
            }
        }
    }
}

@Composable
private fun Thumb(item: FileItem) {
    val picture by produceState<Bitmap?>(null, item.path) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                when (item.kind) {
                    FileKind.IMAGE -> ThumbnailUtils.createImageThumbnail(File(item.path), Size(160, 160), null)
                    FileKind.VIDEO -> ThumbnailUtils.createVideoThumbnail(File(item.path), Size(160, 160), null)
                    else -> null
                }
            }.getOrNull()
        }
    }
    Box(Modifier.size(56.dp).clip(RoundedCornerShape(6.dp)).background(look.field), contentAlignment = Alignment.Center) {
        val p = picture
        if (p != null) Image(p.asImageBitmap(), null, Modifier.size(56.dp), contentScale = ContentScale.Crop)
        else Text(item.name.substringAfterLast('.', "?").uppercase().take(4), style = MaterialTheme.typography.labelMedium)
    }
}

/** Shows the file in the app the phone uses for it, so the user can look before deciding. */
private fun open(ctx: android.content.Context, item: FileItem) {
    runCatching {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", File(item.path))
        val type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(item.name.substringAfterLast('.', "").lowercase()) ?: "*/*"
        ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }
}

/** The question that always comes before anything is moved or deleted. */
@Composable
private fun FileQuestion(vm: MainViewModel) {
    val f = vm.files
    val what by f.ask.collectAsStateWithLifecycle()
    val q = what ?: return
    val title: String
    val body: String
    val lines: List<String>
    val yes: String
    when (q) {
        is FileAsk.Trash -> {
            fun n(vararg k: FileKind) = q.items.count { it.kind in k }
            val images = n(FileKind.IMAGE); val videos = n(FileKind.VIDEO); val docs = n(FileKind.DOCUMENT)
            title = stringResource(R.string.files_ask_trash, q.items.size)
            body = stringResource(R.string.files_ask_trash_info, images, videos, docs, q.items.size - images - videos - docs, formatBytes(q.items.sumOf { it.size }))
            lines = q.items.map { it.name }
            yes = stringResource(R.string.files_yes_trash)
        }
        is FileAsk.Advise -> {
            title = stringResource(R.string.files_ask_advise, q.items.size)
            body = stringResource(R.string.files_ask_advise_info)
            lines = q.items.map { it.name }
            yes = stringResource(R.string.files_yes_advise)
        }
        is FileAsk.Sort -> {
            title = stringResource(R.string.files_ask_sort, q.moves.size)
            body = stringResource(R.string.files_ask_sort_info)
            lines = q.moves.map { it.from.substringAfterLast('/') + " → " + it.to.substringBeforeLast('/').substringAfter("/0/") }
            yes = stringResource(R.string.files_yes_sort)
        }
        is FileAsk.UndoSort -> {
            title = stringResource(R.string.files_ask_unsort, q.moves.size)
            body = stringResource(R.string.files_ask_unsort_info)
            lines = q.moves.map { it.from.substringAfterLast('/') }
            yes = stringResource(R.string.files_yes_unsort)
        }
        is FileAsk.Empty -> {
            title = stringResource(R.string.files_ask_empty, q.entries.size)
            body = stringResource(R.string.files_ask_empty_info, formatBytes(q.entries.sumOf { it.size }))
            lines = q.entries.map { it.name }
            yes = stringResource(R.string.files_yes_empty)
        }
    }
    AskDialog(title, yes, { f.yes() }, { f.no() }) {
        Text(body)
        lines.take(200).forEach { SmallText("• $it", Modifier.padding(top = 4.dp)) }
        if (lines.size > 200) SmallText("+ ${lines.size - 200}")
    }
}
