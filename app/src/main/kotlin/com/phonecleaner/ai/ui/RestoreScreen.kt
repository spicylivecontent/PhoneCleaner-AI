package com.phonecleaner.ai.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.phonecleaner.ai.MainViewModel
import com.phonecleaner.ai.R
import com.phonecleaner.ai.data.ChangeEntity
import com.phonecleaner.ai.ops.Ops

@Composable
fun changeTitle(c: ChangeEntity): String = when (c.kind) {
    Ops.UNINSTALL -> stringResource(R.string.change_uninstalled, c.label)
    Ops.DISABLE -> stringResource(R.string.change_disabled, c.label)
    Ops.SETTING -> stringResource(R.string.change_setting, c.label, c.originalValue, c.newValue)
    Ops.BUCKET -> stringResource(R.string.change_bucket, c.label)
    else -> stringResource(R.string.change_appop, c.label, c.detail, c.originalValue, c.newValue)
}

private fun changeSymbol(c: ChangeEntity) = when (c.kind) {
    Ops.UNINSTALL, Ops.DISABLE -> Symbol.APK
    Ops.SETTING -> Symbol.TUNE
    Ops.BUCKET -> Symbol.SNOW
    else -> Symbol.PERMISSION
}

@Composable
fun RestoreScreen(vm: MainViewModel) {
    val changes by vm.changes.collectAsStateWithLifecycle()
    val active = changes.filter { !it.reverted }

    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 12.dp)) {
            item { Lead(stringResource(R.string.restore_intro), Modifier.padding(horizontal = Measure.edge).padding(bottom = 12.dp)) }
            itemsIndexed(active, key = { _, it -> it.id }) { i, c ->
                Row(Modifier.plate(i == 0, i == active.lastIndex).fillMaxWidth().heightIn(min = Measure.row).padding(start = 14.dp, end = 4.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                    if (c.kind == Ops.DISABLE) AppIcon(c.target) else SymbolPlate(changeSymbol(c))
                    Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                        Text(changeTitle(c), style = MaterialTheme.typography.titleMedium)
                        CommandText(c.target, Modifier.padding(top = 2.dp), look.muted)
                        RowText(formatTime(c.time))
                    }
                    LinkButton(stringResource(R.string.restore_one), { vm.planRevert(listOf(c)) })
                }
            }
            if (active.isEmpty()) item { Empty(Symbol.UNDO, stringResource(R.string.restore_empty)) }
        }
        if (active.isNotEmpty()) Bottom { MainButton(stringResource(R.string.restore_all_fmt, active.size), { vm.planRevert(active) }, Modifier.fillMaxWidth(), symbol = Symbol.UNDO) }
    }
}

@Composable
fun LogScreen(vm: MainViewModel) {
    val logs by vm.logs.collectAsStateWithLifecycle()
    var failed by rememberSaveable { mutableStateOf(false) }
    val shown = if (failed) logs.filter { !it.ok } else logs
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        if (logs.any { !it.ok }) item {
            Choices(listOf(stringResource(R.string.log_all) to false, stringResource(R.string.log_failed, logs.count { !it.ok }) to true), failed, Modifier.padding(horizontal = Measure.edge).padding(bottom = 12.dp)) { failed = it }
        }
        if (logs.isEmpty()) item { Empty(Symbol.LOG, stringResource(R.string.log_empty)) }
        itemsIndexed(shown, key = { _, it -> it.id }) { i, l ->
            Row(Modifier.plate(i == 0, i == shown.lastIndex).fillMaxWidth().padding(14.dp, 12.dp), Arrangement.spacedBy(12.dp)) {
                Icon(if (l.ok) Symbol.CHECK else Symbol.WARNING, size = 20.dp, color = if (l.ok) look.good else look.warning)
                Column(Modifier.weight(1f)) {
                    RowText(formatTime(l.time) + if (l.ok) "" else " · " + stringResource(R.string.log_row_failed), if (l.ok) look.muted else look.warning)
                    if (l.command != "#") CommandText("$ " + l.command, Modifier.padding(top = 2.dp))
                    if (l.result.isNotBlank()) Text(l.result, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodySmall, maxLines = 6)
                }
            }
        }
    }
}
