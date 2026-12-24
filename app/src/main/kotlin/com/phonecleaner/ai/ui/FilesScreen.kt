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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.phonecleaner.ai.MainViewModel
import com.phonecleaner.ai.R
import com.phonecleaner.ai.files.Advice
import com.phonecleaner.ai.files.FileAsk
import com.phonecleaner.ai.files.Opinion
import com.phonecleaner.ai.files.FileItem
import com.phonecleaner.ai.files.FileKind
import com.phonecleaner.ai.files.FileReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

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
        PileList(vm, pile, r, selected) { pileName = null }
        return
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text(stringResource(R.string.files_intro))
        if (!access) {
            SectionCard(stringResource(R.string.files_access_title)) {
                BodyText(stringResource(R.string.files_access_info))
                Button(onClick = {
                    val own = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${ctx.packageName}"))
                    runCatching { ctx.startActivity(own) }.onFailure {
                        runCatching { ctx.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
                    }
                }, modifier = Modifier.padding(top = 8.dp)) { Text(stringResource(R.string.files_access_button)) }
            }
            return@Column
        }
        if (busy) {
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 12.dp))
            BodyText(stringResource(R.string.files_working, found))
        } else Button(onClick = { f.scan() }, modifier = Modifier.padding(top = 12.dp)) {
            Text(stringResource(if (r == null) R.string.files_scan else R.string.scan_again))
        }
        message?.let { Text(it, Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.primary) }

        if (r != null) {
            SectionCard(stringResource(R.string.files_clean)) {
                if (r.duplicates.isNotEmpty()) BodyText(stringResource(R.string.files_duplicates_info, formatBytes(r.duplicateBytes)))
                Pile.entries.forEach { p ->
                    val list = p.of(r)
                    OutlinedButton(onClick = { pileName = p.name }, enabled = list.isNotEmpty() && !busy, modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                        Text(stringResource(p.title) + " · ${list.size} · " + formatBytes(list.sumOf { it.size }))
                    }
                }
            }
            OutlinedButton(onClick = { f.findSimilar() }, enabled = !busy && r.of(FileKind.IMAGE).size > 1, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.files_find_similar))
            }
            SectionCard(stringResource(R.string.files_claude)) {
                BodyText(stringResource(R.string.files_claude_info))
                val docs = r.of(FileKind.DOCUMENT).filter { it.path.substringBeforeLast('/').substringAfterLast('/') in setOf("Download", "Documents", "0") }
                OutlinedButton(onClick = { f.askAdvise(docs) }, enabled = !busy && hasKey && docs.isNotEmpty(), modifier = Modifier.padding(top = 8.dp)) {
                    Text(stringResource(R.string.files_claude_docs, docs.size))
                }
            }
            SectionCard(stringResource(R.string.files_sort)) {
                BodyText(stringResource(R.string.files_sort_info))
                Row(
                    Modifier.fillMaxWidth().toggleable(value = camera, onValueChange = { camera = it }).padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = camera, onCheckedChange = null, modifier = Modifier.padding(end = 12.dp))
                    Text(stringResource(R.string.files_sort_camera))
                }
                Button(onClick = { f.askSort(camera) }, enabled = !busy, modifier = Modifier.padding(top = 8.dp)) { Text(stringResource(R.string.files_sort_button)) }
            }
        }
        if (sorted.isNotEmpty()) OutlinedButton(onClick = { f.askUndoSort() }, enabled = !busy, modifier = Modifier.padding(top = 8.dp)) {
            Text(stringResource(R.string.files_undo_sort, sorted.size))
        }
        SectionCard(stringResource(R.string.files_trash, trash.size)) {
            BodyText(if (trash.isEmpty()) stringResource(R.string.files_trash_empty) else stringResource(R.string.files_trash_info, formatBytes(trash.sumOf { it.size })))
            trash.sortedByDescending { it.time }.take(100).forEach { e ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("${e.name} · ${formatBytes(e.size)}", Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    TextButton(onClick = { f.restore(setOf(e.id)) }, enabled = !busy) { Text(stringResource(R.string.restore_one)) }
                }
            }
            if (trash.isNotEmpty()) Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { f.restore(trash.map { it.id }.toSet()) }, enabled = !busy) { Text(stringResource(R.string.files_restore_all)) }
                OutlinedButton(onClick = { f.askEmpty() }, enabled = !busy) { Text(stringResource(R.string.files_empty_trash)) }
            }
        }
    }
}

@Composable
private fun PileList(vm: MainViewModel, pile: Pile, r: FileReport, selected: Set<String>, back: () -> Unit) {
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
        Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = back) { Text("← " + stringResource(R.string.back)) }
            Text(stringResource(pile.title), Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
            if (pile == Pile.DUPLICATES || pile == Pile.SIMILAR) TextButton(onClick = { f.selectCopies(similar = pile == Pile.SIMILAR) }) { Text(stringResource(R.string.files_select_copies)) }
            if (selected.isNotEmpty()) TextButton(onClick = { f.selectNone() }) { Text(stringResource(R.string.files_select_none)) }
        }
        Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { f.askAdvise(list) }, enabled = !busy && hasKey) { Text(stringResource(R.string.files_ask_claude)) }
            if (list.any { opinions[it.path]?.advice == Advice.PROBABLY_TRASH }) TextButton(onClick = { f.selectAdvised(list) }) { Text(stringResource(R.string.files_select_advised)) }
        }
        if (busy) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(stringResource(R.string.files_working, found), Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall)
        }
        message?.let { Text(it, Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall) }
        LazyColumn(Modifier.weight(1f)) {
            items(list, key = { it.path }) { item ->
                FileRow(item, item.path in selected, keep = item.path in keep, opinion = opinions[item.path]) { f.toggle(item.path) }
                HorizontalDivider()
            }
        }
        Button(onClick = { f.askTrash() }, enabled = chosen.isNotEmpty(), modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Text(stringResource(R.string.files_trash_selected, chosen.size, formatBytes(chosen.sumOf { it.size })))
        }
    }
}

@Composable
private fun FileRow(item: FileItem, checked: Boolean, keep: Boolean, opinion: Opinion?, onToggle: () -> Unit) {
    val ctx = LocalContext.current
    Row(Modifier.fillMaxWidth().padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onCheckedChange = { onToggle() })
        Row(Modifier.weight(1f).clickable { open(ctx, item) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Thumb(item)
            Column(Modifier.padding(start = 10.dp)) {
                Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "${formatBytes(item.size)} · ${formatTime(item.modified).take(10)} · ${item.path.substringBeforeLast('/').substringAfter("/0/")}",
                    style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (opinion != null) Text(
                    "Claude: " + stringResource(
                        when (opinion.advice) {
                            Advice.KEEP -> R.string.advice_keep
                            Advice.PROBABLY_TRASH -> R.string.advice_trash
                            Advice.UNSURE -> R.string.advice_unsure
                        }
                    ) + (if (opinion.reason.isBlank()) "" else " · " + opinion.reason),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary,
                )
                if (keep) Text(stringResource(R.string.files_keep), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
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
    Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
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
    AlertDialog(
        onDismissRequest = { f.no() },
        title = { Text(title) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                Text(body)
                lines.take(200).forEach { Text("• $it", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall) }
                if (lines.size > 200) Text("+ ${lines.size - 200}")
            }
        },
        confirmButton = { Button(onClick = { f.yes() }) { Text(yes) } },
        dismissButton = { TextButton(onClick = { f.no() }) { Text(stringResource(R.string.cancel)) } },
    )
}
