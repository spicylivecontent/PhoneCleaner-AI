package com.phonecleaner.ai.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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

@Composable
fun RestoreScreen(vm: MainViewModel) {
    val changes by vm.changes.collectAsStateWithLifecycle()
    val active = changes.filter { !it.reverted }

    Column(Modifier.fillMaxSize()) {
        BodyText(stringResource(R.string.restore_intro), Modifier.padding(horizontal = Measure.edge))
        LazyColumn(Modifier.weight(1f).padding(top = 12.dp)) {
            items(active, key = { it.id }) { c ->
                Row(
                    Modifier.fillMaxWidth().padding(start = Measure.edge, end = 10.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(changeTitle(c), style = MaterialTheme.typography.titleMedium)
                        CommandText(c.target + " · " + formatTime(c.time), color = look.muted)
                    }
                    LinkButton(stringResource(R.string.restore_one), { vm.planRevert(listOf(c)) })
                }
                HorizontalDivider(Modifier.padding(horizontal = Measure.edge))
            }
            if (active.isEmpty()) item { Text(stringResource(R.string.restore_empty), Modifier.padding(horizontal = Measure.edge, vertical = 12.dp), style = MaterialTheme.typography.titleMedium) }
        }
        Bottom { MainButton(stringResource(R.string.restore_all_fmt, active.size), { vm.planRevert(active) }, Modifier.fillMaxWidth(), active.isNotEmpty()) }
    }
}

@Composable
fun LogScreen(vm: MainViewModel) {
    val logs by vm.logs.collectAsStateWithLifecycle()
    LazyColumn(Modifier.fillMaxSize()) {
        if (logs.isEmpty()) item { Text(stringResource(R.string.log_empty), Modifier.padding(horizontal = Measure.edge, vertical = 12.dp), style = MaterialTheme.typography.titleMedium) }
        items(logs, key = { it.id }) { l ->
            Column(Modifier.fillMaxWidth().padding(horizontal = Measure.edge, vertical = 8.dp)) {
                SmallText(formatTime(l.time) + if (l.ok) "" else "  ✗", color = if (l.ok) look.muted else look.warning)
                if (l.command != "#") CommandText("$ " + l.command)
                if (l.result.isNotBlank()) Text(l.result, style = MaterialTheme.typography.bodySmall, maxLines = 6)
            }
            HorizontalDivider(Modifier.padding(horizontal = Measure.edge))
        }
    }
}
