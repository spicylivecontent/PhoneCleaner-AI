package com.phonecleaner.ai.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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

    Page {
        val i = info
        if (i != null) Sign(
            stringResource(if (i.problems.isEmpty()) R.string.speed_no_problems else R.string.speed_problems), symbol = if (i.problems.isEmpty()) Symbol.CHECK else Symbol.WARNING,
            mood = if (i.problems.isEmpty()) Mood.GOOD else Mood.WARNING,
        ) {
            i.problems.forEach {
                BodyText(
                    when (it) {
                        Problem.STORAGE_FULL -> stringResource(R.string.speed_storage_full)
                        Problem.STORAGE_LOW -> stringResource(R.string.speed_storage_low)
                        Problem.RAM_LOW -> stringResource(R.string.speed_ram_low)
                        Problem.LONG_UPTIME -> stringResource(R.string.speed_uptime, i.uptimeDays)
                        Problem.POWER_SAVING -> stringResource(R.string.speed_power_saving)
                    }
                )
            }
            Text(stringResource(R.string.speed_storage, formatBytes(i.freeStorage), formatBytes(i.totalStorage)), Modifier.padding(top = 14.dp, bottom = 6.dp), style = MaterialTheme.typography.titleSmall)
            if (i.totalStorage > 0) Meter(1f - i.freeStorage / i.totalStorage.toFloat())
            Text(stringResource(R.string.speed_ram, formatBytes(i.freeRam), formatBytes(i.totalRam)), Modifier.padding(top = 14.dp, bottom = 6.dp), style = MaterialTheme.typography.titleSmall)
            if (i.totalRam > 0) Meter(1f - i.freeRam / i.totalRam.toFloat())
        }
        Lead(stringResource(R.string.speed_intro), Modifier.padding(top = 8.dp))
        if (scan == null) {
            BodyText(stringResource(R.string.speed_need_scan), Modifier.padding(top = 8.dp))
            MainButton(stringResource(R.string.apps_next_scan), { vm.go(Screen.SCAN) }, Modifier.fillMaxWidth().padding(top = 14.dp), symbol = Symbol.SCAN)
        } else {
            val plan = remember(scan) { vm.speedPlan() }
            Section(stringResource(R.string.speed_do)) {
                Does(Symbol.CACHE, stringResource(R.string.speed_do_cache))
                plan.count { it.kind == Ops.COMPILE }.let { if (it > 0) Does(Symbol.PLAY, stringResource(R.string.speed_do_compile, it)) }
                plan.count { it.kind == Ops.BUCKET }.let { if (it > 0) Does(Symbol.SNOW, stringResource(R.string.speed_do_bucket, it)) }
                CheckRow(stringResource(R.string.speed_measure), measure, Modifier.padding(top = 8.dp)) { measure = it }
                if (!ready) WarningText(stringResource(R.string.need_shizuku))
                MainButton(stringResource(R.string.speed_start), { vm.planSpeed(measure) }, Modifier.fillMaxWidth().padding(top = 12.dp), ready && !work.running && !auto.running, Symbol.SPEED)
            }
        }
        if (!i?.memory.isNullOrEmpty()) Section(stringResource(R.string.speed_memory)) {
            val most = i!!.memory.maxOf { it.second }.coerceAtLeast(1)
            i.memory.forEach { (name, bytes) -> ValueRow(name, formatBytes(bytes), part = bytes / most.toFloat()) }
            SmallText(stringResource(R.string.speed_memory_note), Modifier.padding(top = 8.dp))
        }
        val large = scan?.apps.orEmpty().filter { it.installed && !it.isSystem && it.storageBytes != null }.sortedByDescending { it.storageBytes }.take(8)
        if (large.isNotEmpty()) Section(stringResource(R.string.speed_large)) {
            large.forEach { a -> ValueRow(a.label, formatBytes(a.storageBytes!!), a.lastUsed?.let { stringResource(R.string.fact_last_used, it.take(10)) }, a.storageBytes!! / large.first().storageBytes!!.toFloat()) }
        }
        Group(modifier = Modifier.padding(top = 26.dp)) { LineRow(stringResource(R.string.speed_more), null, symbol = Symbol.ANIMATION) { vm.go(Screen.OPTIMIZE) } }
    }
}

@Composable
private fun Does(symbol: Symbol, text: String) = Row(Modifier.fillMaxWidth().padding(top = 10.dp), Arrangement.spacedBy(14.dp)) {
    SymbolPlate(symbol, size = 34.dp)
    Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
}
