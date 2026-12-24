package com.phonecleaner.ai.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.phonecleaner.ai.MainViewModel
import com.phonecleaner.ai.R
import com.phonecleaner.ai.Screen
import com.phonecleaner.ai.ops.Ops
import com.phonecleaner.ai.speed.SpeedInfo.Problem

/** Finds out why the phone is slow, and does what really helps. Costs no API money. */
@Composable
fun SpeedScreen(vm: MainViewModel) {
    val info by vm.speed.collectAsStateWithLifecycle()
    val scan by vm.scan.collectAsStateWithLifecycle()
    val ready by vm.shellReady.collectAsStateWithLifecycle()
    val work by vm.work.collectAsStateWithLifecycle()
    val auto by vm.auto.collectAsStateWithLifecycle()
    var measure by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(ready, scan) { vm.loadSpeed() }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text(stringResource(R.string.speed_intro))
        val i = info
        if (i != null) {
            SectionCard(
                stringResource(if (i.problems.isEmpty()) R.string.speed_no_problems else R.string.speed_problems),
                container = if (i.problems.isEmpty()) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.errorContainer,
            ) {
                i.problems.forEach {
                    BodyText(
                        "• " + when (it) {
                            Problem.STORAGE_FULL -> stringResource(R.string.speed_storage_full)
                            Problem.STORAGE_LOW -> stringResource(R.string.speed_storage_low)
                            Problem.RAM_LOW -> stringResource(R.string.speed_ram_low)
                            Problem.LONG_UPTIME -> stringResource(R.string.speed_uptime, i.uptimeDays)
                            Problem.POWER_SAVING -> stringResource(R.string.speed_power_saving)
                        }
                    )
                }
                BodyText(stringResource(R.string.speed_storage, formatBytes(i.freeStorage), formatBytes(i.totalStorage)))
                BodyText(stringResource(R.string.speed_ram, formatBytes(i.freeRam), formatBytes(i.totalRam)))
            }
        }
        if (scan == null) {
            BodyText(stringResource(R.string.speed_need_scan))
            Button(onClick = { vm.go(Screen.SCAN) }, modifier = Modifier.padding(top = 8.dp)) { Text(stringResource(R.string.step_scan)) }
        } else {
            val plan = remember(scan) { vm.speedPlan() }
            SectionCard(stringResource(R.string.speed_do)) {
                BodyText("• " + stringResource(R.string.speed_do_cache))
                BodyText("• " + stringResource(R.string.speed_do_compile, plan.count { it.kind == Ops.COMPILE }))
                BodyText("• " + stringResource(R.string.speed_do_bucket, plan.count { it.kind == Ops.BUCKET }))
                Row(
                    Modifier.fillMaxWidth().toggleable(value = measure, onValueChange = { measure = it }).padding(top = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = measure, onCheckedChange = null, modifier = Modifier.padding(end = 12.dp))
                    Text(stringResource(R.string.speed_measure))
                }
                if (!ready) Text(stringResource(R.string.need_shizuku), Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.error)
                Button(
                    onClick = { vm.planSpeed(measure) }, enabled = ready && !work.running && !auto.running,
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                ) { Text(stringResource(R.string.speed_start)) }
            }
        }
        if (!i?.memory.isNullOrEmpty()) SectionCard(stringResource(R.string.speed_memory)) {
            i!!.memory.forEach { (name, bytes) -> BodyText("$name: ${formatBytes(bytes)}") }
            BodyText(stringResource(R.string.speed_memory_note))
        }
        val large = scan?.apps.orEmpty().filter { it.installed && !it.isSystem && it.storageBytes != null }.sortedByDescending { it.storageBytes }.take(8)
        if (large.isNotEmpty()) SectionCard(stringResource(R.string.speed_large)) {
            large.forEach { a -> BodyText("${a.label}: ${formatBytes(a.storageBytes!!)}" + (a.lastUsed?.let { " · " + stringResource(R.string.fact_last_used, it.take(10)) } ?: "")) }
        }
        OutlinedButton(onClick = { vm.go(Screen.OPTIMIZE) }, modifier = Modifier.padding(top = 8.dp)) { Text(stringResource(R.string.speed_more)) }
    }
}
