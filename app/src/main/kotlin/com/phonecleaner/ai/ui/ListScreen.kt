package com.phonecleaner.ai.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.phonecleaner.ai.MainViewModel
import com.phonecleaner.ai.MainViewModel.Group
import com.phonecleaner.ai.R
import com.phonecleaner.ai.scan.LockReason

private fun groupTitle(g: Group) = when (g) {
    Group.MALWARE -> R.string.group_malware
    Group.ADS -> R.string.group_ads
    Group.SAFE -> R.string.group_safe
    Group.UNSURE -> R.string.group_unsure
    Group.LOCKED -> R.string.group_locked
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListScreen(vm: MainViewModel) {
    val rows by vm.rows.collectAsStateWithLifecycle()
    val selected by vm.selected.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var collapsed by rememberSaveable { mutableStateOf(setOf(Group.LOCKED.name)) }
    var detail by remember { mutableStateOf<MainViewModel.Row?>(null) }

    val q = query.trim().lowercase()
    val filtered = if (q.isEmpty()) rows else rows.filter {
        it.app.label.lowercase().contains(q) || it.app.pkg.lowercase().contains(q) ||
            it.analysis?.whatItDoes?.lowercase()?.contains(q) == true
    }
    val grouped = filtered.groupBy { it.group }

    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 12.dp)) {
            for (g in Group.entries) {
                val items = grouped[g].orEmpty()
                // An empty group says nothing. All of them stay when nothing has been found, so that the headings explain the list.
                if (items.isEmpty() && rows.isNotEmpty()) continue
                val isCollapsed = g.name in collapsed && q.isEmpty()
                item(key = "h-${g.name}") {
                    GroupHeading(g, items, isCollapsed) { collapsed = if (g.name in collapsed) collapsed - g.name else collapsed + g.name }
                }
                if (!isCollapsed) itemsIndexed(items, key = { _, it -> it.app.pkg }) { i, row ->
                    AppRow(row, row.app.pkg in selected, Modifier.plate(i == 0, i == items.lastIndex), onToggle = { vm.toggle(row.app.pkg, it) }, onClick = { detail = row })
                }
            }
            if (filtered.isEmpty() && q.isNotEmpty()) item { Empty(Symbol.SEARCH, stringResource(R.string.list_no_hits)) }
        }
        // Searching and choosing sit at the bottom, where the thumb is.
        Column(Modifier.padding(horizontal = Measure.edge)) {
            Field(query, { query = it }, stringResource(R.string.list_search), symbol = Symbol.SEARCH)
            FlowRow(Modifier.fillMaxWidth().padding(start = Measure.inside, top = 4.dp), Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.list_selected_fmt, selected.size), style = MaterialTheme.typography.titleMedium)
                val room = rows.filter { it.app.pkg in selected }.sumOf { it.app.storageBytes ?: 0L }
                Text(if (room > 0) formatBytes(room) else "", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = look.muted)
                LinkButton(stringResource(R.string.list_reset), { vm.resetSelection() })
                LinkButton(stringResource(R.string.list_uncheck_all), { vm.uncheckAll() })
            }
        }
        Bottom {
            MainButton(stringResource(R.string.clean_button_fmt, selected.size), { vm.planClean() }, Modifier.fillMaxWidth(), selected.isNotEmpty(), Symbol.BROOM)
            SmallText(stringResource(R.string.clean_button_hint), Modifier.padding(top = 6.dp))
        }
    }

    detail?.let { row ->
        ModalBottomSheet(
            onDismissRequest = { detail = null }, containerColor = look.ground,
            dragHandle = { val close = stringResource(R.string.close); BottomSheetDefaults.DragHandle(Modifier.semantics { contentDescription = close }) },
        ) { DetailSheet(row) }
    }
}

private fun groupSymbol(g: Group) = when (g) {
    Group.MALWARE -> Symbol.MALWARE
    Group.ADS -> Symbol.ADS
    Group.SAFE -> Symbol.SAFE
    Group.UNSURE -> Symbol.UNSURE
    Group.LOCKED -> Symbol.LOCK
}

/** Opens and closes the group. */
@Composable
private fun GroupHeading(g: Group, items: List<MainViewModel.Row>, closed: Boolean, onClick: () -> Unit) {
    val color = if (g == Group.MALWARE && items.isNotEmpty()) look.warning else look.text
    val state = stringResource(if (closed) R.string.hidden else R.string.shown)
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).semantics { heading(); stateDescription = state }.padding(start = Measure.edge + Measure.inside, end = Measure.edge + 14.dp, top = 18.dp, bottom = 10.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Icon(groupSymbol(g), size = 22.dp, color = if (g == Group.MALWARE && items.isNotEmpty()) look.warning else look.line)
        Text(stringResource(groupTitle(g)), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, color = color)
        Text("${items.size}", style = MaterialTheme.typography.titleMedium.figures, color = look.muted)
        Icon(if (closed) Symbol.DOWN else Symbol.UP, size = 20.dp, color = look.muted)
    }
}

@Composable
private fun AppRow(row: MainViewModel.Row, checked: Boolean, modifier: Modifier, onToggle: (Boolean) -> Unit, onClick: () -> Unit) {
    val name = row.app.label
    Row(modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        // Its own part of the row: a tick must not be set by someone who only wants to read.
        Box(Modifier.size(54.dp, 64.dp).toggleable(checked, row.selectable, Role.Checkbox, onValueChange = onToggle).semantics { contentDescription = name }, Alignment.Center) {
            if (row.selectable) Tick(checked) else Icon(Symbol.LOCK, size = 20.dp, color = look.muted)
        }
        AppIcon(row.app.pkg)
        Column(Modifier.weight(1f).padding(start = 14.dp, top = 10.dp, bottom = 10.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                Text(name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                row.app.storageBytes?.let { Text(formatBytes(it), style = MaterialTheme.typography.bodySmall.figures, color = look.muted) }
            }
            RowText(row.app.pkg, lines = 1)
            val sub = row.analysis?.whatItDoes ?: when {
                row.app.locked -> stringResource(lockText(row.app.lockReason))
                else -> stringResource(R.string.list_not_analysed)
            }
            RowText(sub, look.text, 2)
        }
    }
}

private fun lockText(r: LockReason?) = when (r) {
    LockReason.LAUNCHER -> R.string.lock_launcher
    LockReason.KEYBOARD -> R.string.lock_keyboard
    LockReason.DEFAULT_APP -> R.string.lock_default_app
    LockReason.PERSISTENT -> R.string.lock_persistent
    LockReason.RESOURCE_OVERLAY -> R.string.lock_overlay
    LockReason.SELF -> R.string.lock_self
    LockReason.UNKNOWN -> R.string.lock_unknown
    else -> R.string.lock_core
}

@Composable
private fun DetailSheet(row: MainViewModel.Row) {
    val app = row.app
    val a = row.analysis
    val ctx = LocalContext.current
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = Measure.edge).padding(bottom = 32.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = Measure.inside), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            AppIcon(app.pkg, 52.dp)
            Column(Modifier.weight(1f)) {
                Text(app.label, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                RowText(app.pkg)
            }
        }
        Row(Modifier.padding(horizontal = Measure.inside).padding(top = 12.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            val color = if (row.group == Group.MALWARE) look.warning else look.line
            Icon(groupSymbol(row.group), size = 20.dp, color = color)
            Text(stringResource(groupTitle(row.group)), style = MaterialTheme.typography.titleMedium, color = color)
        }
        if (app.locked) BodyText(stringResource(lockText(app.lockReason)))
        if (a != null) {
            Label(R.string.detail_what); BodyText(a.whatItDoes)
            Label(R.string.detail_verdict)
            BodyText(
                stringResource(
                    when (a.verdict) {
                        "safe" -> R.string.verdict_safe
                        "caution" -> R.string.verdict_caution
                        else -> R.string.verdict_keep
                    }
                )
            )
            Label(R.string.detail_risk); BodyText(a.risk.ifBlank { "–" })
            if (a.isAdOrTracker) BodyText("• " + stringResource(R.string.flag_ads))
            if (a.suspectedMalware) BodyText("• " + stringResource(R.string.flag_malware))
        } else if (!app.locked) {
            BodyText(stringResource(R.string.list_not_analysed))
        }
        Label(R.string.detail_facts)
        val facts = buildList {
            add(stringResource(if (app.isSystem) R.string.fact_system else R.string.fact_user))
            add(stringResource(R.string.fact_installer, app.installer ?: "–"))
            if (app.sideloaded) add(stringResource(R.string.fact_sideloaded))
            if (!app.hasLauncherIcon) add(stringResource(R.string.fact_no_icon))
            if (app.overlay) add(stringResource(R.string.fact_overlay))
            if (app.deviceAdmin) add(stringResource(R.string.fact_admin))
            if (app.accessibility) add(stringResource(R.string.fact_accessibility))
            if (app.suspicious) add(stringResource(R.string.fact_suspicious))
            if (!app.enabled) add(stringResource(R.string.fact_disabled))
            app.storageBytes?.let { add(stringResource(R.string.fact_storage, formatBytes(it))) }
            app.dataBytes?.let { add(stringResource(R.string.fact_data, formatBytes(it))) }
            app.lastUsed?.let { add(stringResource(R.string.fact_last_used, it)) }
        }
        facts.forEach { BodyText("• $it") }
        if (app.dangerousPerms.isNotEmpty()) {
            Label(R.string.detail_perms)
            BodyText(app.dangerousPerms.joinToString(", ") { it.lowercase() })
        }
        val sources = a?.sources?.split('\n')?.filter { it.isNotBlank() }.orEmpty()
        if (a != null) {
            Label(R.string.detail_sources)
            if (sources.isEmpty()) BodyText(stringResource(R.string.detail_no_sources))
            sources.forEach { url ->
                Text(
                    url,
                    Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button) {
                        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                    }.fillMaxWidth().heightIn(min = Measure.touch).padding(horizontal = Measure.inside, vertical = 12.dp),
                    color = look.line,
                    textDecoration = TextDecoration.Underline,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun Label(id: Int) {
    Text(stringResource(id), Modifier.padding(horizontal = Measure.inside).padding(top = 18.dp).semantics { heading() }, style = MaterialTheme.typography.labelLarge, color = look.line)
}
