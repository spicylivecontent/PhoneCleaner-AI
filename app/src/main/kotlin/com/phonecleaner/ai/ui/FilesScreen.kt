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
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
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
import com.phonecleaner.ai.files.TrashEntry
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class Pile(val title: Int, val symbol: Symbol, /** Pictures are chosen by looking at them, everything else by name. */ val pictures: Boolean = false) {
    DUPLICATES(R.string.pile_duplicates, Symbol.COPIES), SIMILAR(R.string.pile_similar, Symbol.SIMILAR), LARGE(R.string.pile_large, Symbol.LARGE),
    SCREENSHOTS(R.string.pile_screenshots, Symbol.SCREENSHOT, true), DOWNLOADS(R.string.pile_downloads, Symbol.DOWNLOAD), APKS(R.string.pile_apks, Symbol.APK),
    IMAGES(R.string.pile_images, Symbol.IMAGE, true), VIDEOS(R.string.pile_videos, Symbol.VIDEO, true), DOCUMENTS(R.string.pile_documents, Symbol.DOCUMENT);

    /** Files that belong together stand together. Most piles are one single group. */
    fun groups(r: FileReport): List<List<FileItem>> = when (this) {
        DUPLICATES -> r.duplicates
        SIMILAR -> r.similar
        LARGE -> listOf(r.large)
        SCREENSHOTS -> listOf(r.screenshots)
        DOWNLOADS -> listOf(r.oldDownloads)
        APKS -> listOf(r.apks)
        IMAGES -> listOf(r.of(FileKind.IMAGE).sortedByDescending { it.size })
        VIDEOS -> listOf(r.of(FileKind.VIDEO).sortedByDescending { it.size })
        DOCUMENTS -> listOf(r.of(FileKind.DOCUMENT).sortedByDescending { it.size })
    }
    val clean get() = ordinal < IMAGES.ordinal
}
private const val TRASH = "TRASH"

/** What the cleaning lists hold together, counted once each, and without the copy of every file that stays. */
private fun canGo(r: FileReport): Long {
    val stays = r.duplicates.mapNotNull { it.firstOrNull()?.path }.toSet()
    return (r.duplicates.flatMap { it.drop(1) } + r.screenshots + r.oldDownloads + r.apks).distinctBy { it.path }.filter { it.path !in stays }.sumOf { it.size }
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
    val pileName by vm.filePile.collectAsStateWithLifecycle()
    var camera by rememberSaveable { mutableStateOf(false) }
    val ctx = LocalContext.current
    LifecycleResumeEffect(Unit) {
        f.refresh()
        onPauseOrDispose { }
    }
    FileQuestion(vm)
    val r = report
    if (pileName == TRASH) {
        BackHandler { vm.filePile.value = null }
        TrashList(vm, trash)
        return
    }
    val pile = pileName?.let { runCatching { Pile.valueOf(it) }.getOrNull() }
    if (pile != null && r != null) {
        BackHandler { vm.filePile.value = null }
        PileList(vm, pile, r, selected)
        return
    }

    Page {
        if (!access) {
            Sign(stringResource(R.string.files_access_title), symbol = Symbol.FOLDER) {
                BodyText(stringResource(R.string.files_access_info), color = look.muted)
                MainButton(stringResource(R.string.files_access_button), {
                    val own = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${ctx.packageName}"))
                    runCatching { ctx.startActivity(own) }.onFailure {
                        runCatching { ctx.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
                    }
                }, Modifier.fillMaxWidth().padding(top = 16.dp))
            }
            BodyText(stringResource(R.string.files_intro), Modifier.padding(top = 8.dp), look.muted)
            return@Page
        }
        if (busy) Sign(stringResource(R.string.files_working, found), symbol = Symbol.SEARCH) { SignProgress() }
        else if (r == null) Sign(stringResource(R.string.files_not_looked), symbol = Symbol.FOLDER) {
            BodyText(stringResource(R.string.files_intro), color = look.muted)
            MainButton(stringResource(R.string.files_scan), { f.scan() }, Modifier.fillMaxWidth().padding(top = 16.dp), symbol = Symbol.SEARCH)
        } else {
            val room = canGo(r)
            Sign(null, mood = if (room == 0L) Mood.GOOD else Mood.NORMAL) {
                Text(stringResource(if (room > 0) R.string.files_can_go else R.string.files_tidy), style = MaterialTheme.typography.titleSmall, color = look.muted)
                Text(if (room > 0) formatBytes(room) else stringResource(R.string.files_count, r.files.size), style = MaterialTheme.typography.displayLarge.figures)
                BodyText(stringResource(R.string.files_all, r.files.size, formatBytes(r.files.sumOf { it.size })), color = look.muted)
                Buttons { SideButton(stringResource(R.string.scan_again), { f.scan() }, symbol = Symbol.REFRESH) }
            }
        }
        FileMessage(vm)

        if (r != null) {
            Group(stringResource(R.string.files_clean)) {
                Pile.entries.filter { it.clean && it != Pile.SIMILAR }.forEach { PileRow(it, r, busy) { vm.filePile.value = it.name } }
                if (r.similar.isNotEmpty()) PileRow(Pile.SIMILAR, r, busy) { vm.filePile.value = Pile.SIMILAR.name }
                else LineRow(stringResource(R.string.files_find_similar), stringResource(R.string.files_find_similar_info), symbol = Symbol.SIMILAR, arrow = false, enabled = !busy && r.of(FileKind.IMAGE).size > 1) { f.findSimilar() }
            }
            Group(stringResource(R.string.files_everything)) { Pile.entries.filter { !it.clean }.forEach { PileRow(it, r, busy) { vm.filePile.value = it.name } } }
            Section(stringResource(R.string.files_sort)) {
                BodyText(stringResource(R.string.files_sort_info))
                CheckRow(stringResource(R.string.files_sort_camera), camera, Modifier.padding(top = 6.dp)) { camera = it }
                SideButton(stringResource(R.string.files_sort_button), { f.askSort(camera) }, Modifier.fillMaxWidth().padding(top = 12.dp), !busy, Symbol.SORT)
                if (sorted.isNotEmpty()) SideButton(stringResource(R.string.files_undo_sort, sorted.size), { f.askUndoSort() }, Modifier.fillMaxWidth().padding(top = 8.dp), !busy, Symbol.UNDO)
            }
            val docs = r.of(FileKind.DOCUMENT).filter { it.path.substringBeforeLast('/').substringAfterLast('/') in setOf("Download", "Documents", "0") }
            if (docs.isNotEmpty()) Section(stringResource(R.string.files_claude)) {
                BodyText(stringResource(R.string.files_claude_info))
                if (!hasKey) WarningText(stringResource(R.string.research_need_key))
                Buttons { SideButton(stringResource(R.string.files_claude_docs, docs.size), { f.askAdvise(docs) }, enabled = !busy && hasKey, symbol = Symbol.SPARKLES) }
            }
        } else if (sorted.isNotEmpty()) Buttons { SideButton(stringResource(R.string.files_undo_sort, sorted.size), { f.askUndoSort() }, enabled = !busy, symbol = Symbol.UNDO) }
        Group(modifier = Modifier.padding(top = 26.dp)) {
            LineRow(
                stringResource(R.string.files_trash, trash.size), if (trash.isEmpty()) stringResource(R.string.files_trash_empty) else stringResource(R.string.files_trash_short),
                symbol = Symbol.TRASH, value = if (trash.isEmpty()) null else formatBytes(trash.sumOf { it.size }), enabled = trash.isNotEmpty(),
            ) { vm.filePile.value = TRASH }
        }
    }
}

/** What happened last, with undo right next to it when something was thrown away. */
@Composable
private fun FileMessage(vm: MainViewModel, modifier: Modifier = Modifier) {
    val f = vm.files
    val message by f.message.collectAsStateWithLifecycle()
    val undo by f.undo.collectAsStateWithLifecycle()
    val busy by f.busy.collectAsStateWithLifecycle()
    message?.let { DoneText(it, modifier, if (undo.isNotEmpty() && !busy) stringResource(R.string.undo) else null) { f.restore(undo) } }
}

@Composable
private fun PileRow(p: Pile, r: FileReport, busy: Boolean, onClick: () -> Unit) {
    val list = p.groups(r).flatten()
    LineRow(
        stringResource(p.title), if (list.isEmpty()) stringResource(R.string.files_none) else stringResource(R.string.files_count, list.size), symbol = p.symbol,
        value = if (list.isEmpty()) null else formatBytes(list.sumOf { it.size }), enabled = list.isNotEmpty() && !busy, onClick = onClick,
    )
}

/** The name of the list one is in, for the line at the top. Null on the page with all the lists. */
@Composable
fun fileListTitle(name: String?, trash: Int): String? = if (name == TRASH) stringResource(R.string.files_trash, trash) else Pile.entries.firstOrNull { it.name == name }?.let { stringResource(it.title) }

@Composable
private fun TrashList(vm: MainViewModel, trash: List<TrashEntry>) {
    val f = vm.files
    val busy by f.busy.collectAsStateWithLifecycle()
    val list = trash.sortedByDescending { it.time }
    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 12.dp)) {
            item {
                Column(Modifier.padding(horizontal = Measure.edge).padding(bottom = 14.dp)) {
                    if (trash.isNotEmpty()) BodyText(stringResource(R.string.files_trash_info, formatBytes(trash.sumOf { it.size })), color = look.muted)
                    FileMessage(vm)
                }
            }
            if (list.isEmpty()) item { Empty(Symbol.TRASH, stringResource(R.string.files_trash_empty)) }
            itemsIndexed(list, key = { _, e -> e.id }) { i, e ->
                Row(Modifier.plate(i == 0, i == list.lastIndex).fillMaxWidth().heightIn(min = Measure.row).padding(start = 14.dp, end = 4.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                    SymbolPlate(kindSymbol(e.kind))
                    Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                        Text(e.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                        RowText("${formatBytes(e.size)} · ${formatTime(e.time)}")
                    }
                    LinkButton(stringResource(R.string.restore_one), { f.restore(setOf(e.id)) }, enabled = !busy)
                }
            }
        }
        if (trash.isNotEmpty()) Bottom {
            MainButton(stringResource(R.string.files_restore_all), { f.restore(trash.map { it.id }.toSet()) }, Modifier.fillMaxWidth(), !busy, Symbol.UNDO)
            SideButton(stringResource(R.string.files_empty_trash), { f.askEmpty() }, Modifier.fillMaxWidth().padding(top = 8.dp), !busy, Symbol.TRASH)
        }
    }
}

private fun kindSymbol(k: FileKind) = when (k) {
    FileKind.IMAGE -> Symbol.IMAGE
    FileKind.VIDEO -> Symbol.VIDEO
    FileKind.APK -> Symbol.APK
    else -> Symbol.DOCUMENT
}

@Composable
private fun PileList(vm: MainViewModel, pile: Pile, r: FileReport, selected: Set<String>) {
    val f = vm.files
    val groups = pile.groups(r)
    val list = groups.flatten()
    // Where files are alike: the copy the app suggests keeping.
    val keep = if (pile == Pile.DUPLICATES || pile == Pile.SIMILAR) groups.mapNotNull { it.firstOrNull()?.path }.toSet() else emptySet()
    val opinions by f.opinions.collectAsStateWithLifecycle()
    val busy by f.busy.collectAsStateWithLifecycle()
    val found by f.found.collectAsStateWithLifecycle()
    val hasKey by vm.hasApiKey.collectAsStateWithLifecycle()
    val chosen = r.files.filter { it.path in selected }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = Measure.edge)) {
            Buttons(Modifier.padding(bottom = 12.dp)) {
                if (keep.isNotEmpty()) SideButton(stringResource(R.string.files_select_copies), { f.selectCopies(similar = pile == Pile.SIMILAR) }, symbol = Symbol.COPIES)
                else if (list.isNotEmpty()) SideButton(stringResource(if (selected.containsAll(list.map { it.path })) R.string.files_select_none else R.string.files_select_all), { f.selectAll(list) }, symbol = Symbol.SELECT)
                if (list.any { opinions[it.path]?.advice == Advice.PROBABLY_TRASH }) SideButton(stringResource(R.string.files_select_advised), { f.selectAdvised(list) }, symbol = Symbol.SELECT)
                if (hasKey) SideButton(stringResource(R.string.files_ask_claude), { f.askAdvise(list) }, enabled = !busy, symbol = Symbol.SPARKLES)
                if (selected.isNotEmpty() && keep.isNotEmpty()) LinkButton(stringResource(R.string.files_select_none), { f.selectNone() })
            }
            if (busy) Sign(stringResource(R.string.files_working, found), Modifier.padding(bottom = 12.dp)) { SignProgress() }
            else FileMessage(vm, Modifier.padding(bottom = 12.dp))
        }
        if (list.isEmpty()) Box(Modifier.weight(1f)) { Empty(Symbol.CHECK, stringResource(R.string.files_none)) }
        else if (pile.pictures) LazyVerticalGrid(
            GridCells.Adaptive(104.dp), Modifier.weight(1f).padding(horizontal = Measure.edge).clip(RoundedCornerShape(topStart = Measure.corner, topEnd = Measure.corner)),
            contentPadding = PaddingValues(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp), horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) { gridItems(list, key = { it.path }) { item -> PictureCell(item, item.path in selected, opinions[item.path]) { f.toggle(item.path) } } }
        else LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 12.dp), verticalArrangement = Arrangement.Top) {
            groups.forEachIndexed { n, group ->
                if (n > 0) item(key = "gap-$n") { Spacer(Modifier.height(12.dp)) }
                itemsIndexed(group, key = { _, it -> it.path }) { i, item ->
                    FileRow(item, item.path in selected, item.path in keep, opinions[item.path], Modifier.plate(i == 0, i == group.lastIndex)) { f.toggle(item.path) }
                }
            }
        }
        Bottom {
            MainButton(
                if (chosen.isEmpty()) stringResource(R.string.files_choose) else stringResource(R.string.files_trash_selected, chosen.size, formatBytes(chosen.sumOf { it.size })),
                { f.askTrash() }, Modifier.fillMaxWidth(), chosen.isNotEmpty() && !busy, Symbol.TRASH,
            )
        }
    }
}

/** A picture to choose by looking at it. Pressing marks it, and the corner opens it. */
@Composable
private fun PictureCell(item: FileItem, checked: Boolean, opinion: Opinion?, onToggle: () -> Unit) {
    val ctx = LocalContext.current
    val name = "${item.name}, ${formatBytes(item.size)}, ${formatDate(item.modified)}"
    val show = stringResource(R.string.files_open, item.name)
    Box(Modifier.aspectRatio(1f).clip(RoundedCornerShape(Measure.inner)).background(look.field)) {
        Box(Modifier.fillMaxSize().toggleable(checked, role = Role.Checkbox) { onToggle() }.semantics { contentDescription = name }) {
            Thumb(item, Modifier.fillMaxSize().clearAndSetSemantics { })
            if (checked) Box(Modifier.fillMaxSize().background(look.line.copy(alpha = .34f)).border(3.dp, look.line, RoundedCornerShape(Measure.inner)))
            Box(Modifier.padding(6.dp).clip(CircleShape).background(look.ground.copy(alpha = .6f))) { Tick(checked) }
            Text(
                formatBytes(item.size) + if (opinion?.advice == Advice.PROBABLY_TRASH) " · Claude" else "",
                Modifier.align(Alignment.BottomStart).padding(5.dp).clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = .62f)).padding(horizontal = 6.dp, vertical = 1.dp).clearAndSetSemantics { },
                style = MaterialTheme.typography.labelSmall.figures, color = Color.White, maxLines = 1,
            )
        }
        Box(Modifier.align(Alignment.TopEnd).size(Measure.touch).clickable(role = Role.Button) { open(ctx, item) }.semantics { contentDescription = show }, Alignment.Center) {
            Box(Modifier.size(28.dp).clip(CircleShape).background(Color.Black.copy(alpha = .62f)), Alignment.Center) { Icon(Symbol.OPEN, size = 16.dp, color = Color.White) }
        }
    }
}

@Composable
private fun FileRow(item: FileItem, checked: Boolean, keep: Boolean, opinion: Opinion?, modifier: Modifier, onToggle: () -> Unit) {
    val ctx = LocalContext.current
    Row(modifier.fillMaxWidth().padding(end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(54.dp, 72.dp).toggleable(checked, role = Role.Checkbox) { onToggle() }.semantics { contentDescription = item.name }, Alignment.Center) { Tick(checked) }
        Row(Modifier.weight(1f).clickable(role = Role.Button) { open(ctx, item) }.padding(vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Thumb(item, Modifier.size(56.dp).clip(RoundedCornerShape(12.dp)))
            Column(Modifier.weight(1f)) {
                Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                RowText("${formatBytes(item.size)} · ${formatDate(item.modified)} · ${item.path.substringBeforeLast('/').substringAfter("/0/")}")
                if (opinion != null) RowText(
                    "Claude: " + stringResource(
                        when (opinion.advice) {
                            Advice.KEEP -> R.string.advice_keep
                            Advice.PROBABLY_TRASH -> R.string.advice_trash
                            Advice.UNSURE -> R.string.advice_unsure
                        }
                    ) + (if (opinion.reason.isBlank()) "" else " · " + opinion.reason),
                    look.text,
                )
                if (keep) RowText(stringResource(R.string.files_keep), look.good)
            }
        }
    }
}

@Composable
private fun Thumb(item: FileItem, modifier: Modifier) {
    val picture by produceState<Bitmap?>(null, item.path) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                when (item.kind) {
                    FileKind.IMAGE -> ThumbnailUtils.createImageThumbnail(File(item.path), Size(240, 240), null)
                    FileKind.VIDEO -> ThumbnailUtils.createVideoThumbnail(File(item.path), Size(240, 240), null)
                    else -> null
                }
            }.getOrNull()
        }
    }
    Box(modifier.background(look.high), contentAlignment = Alignment.Center) {
        val p = picture
        if (p != null) Image(p.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Text(item.name.substringAfterLast('.', "?").uppercase().take(4), style = MaterialTheme.typography.labelMedium, color = look.muted)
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
    val symbol = when (q) {
        is FileAsk.Trash, is FileAsk.Empty -> Symbol.TRASH
        is FileAsk.Advise -> Symbol.SPARKLES
        is FileAsk.Sort -> Symbol.SORT
        is FileAsk.UndoSort -> Symbol.UNDO
    }
    AskDialog(title, yes, { f.yes() }, { f.no() }, symbol = symbol, color = if (q is FileAsk.Empty) look.danger else look.line) {
        Text(body)
        lines.take(200).forEach { SmallText("• $it", Modifier.padding(top = 4.dp)) }
        if (lines.size > 200) SmallText("+ ${lines.size - 200}")
    }
}
