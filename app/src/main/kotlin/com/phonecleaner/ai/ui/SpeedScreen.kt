package com.phonecleaner.ai.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
        BodyText(stringResource(R.string.speed_intro))
        val i = info
        if (i != null) {
            Section(stringResource(if (i.problems.isEmpty()) R.string.speed_no_problems else R.string.speed_problems), warning = i.problems.isNotEmpty()) {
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
                SmallText(stringResource(R.string.speed_storage, formatBytes(i.freeStorage), formatBytes(i.totalStorage)), Modifier.padding(top = 6.dp))
                SmallText(stringResource(R.string.speed_ram, formatBytes(i.freeRam), formatBytes(i.totalRam)))
            }
        }
        if (scan == null) {
            BodyText(stringResource(R.string.speed_need_scan), Modifier.padding(top = 16.dp))
            MainButton(stringResource(R.string.step_scan), { vm.go(Screen.SCAN) }, Modifier.fillMaxWidth().padding(top = 12.dp))
        } else {
            val plan = remember(scan) { vm.speedPlan() }
            Section(stringResource(R.string.speed_do)) {
                BodyText("• " + stringResource(R.string.speed_do_cache))
                BodyText("• " + stringResource(R.string.speed_do_compile, plan.count { it.kind == Ops.COMPILE }))
                BodyText("• " + stringResource(R.string.speed_do_bucket, plan.count { it.kind == Ops.BUCKET }))
                CheckRow(stringResource(R.string.speed_measure), measure, Modifier.padding(top = 8.dp)) { measure = it }
                if (!ready) WarningText(stringResource(R.string.need_shizuku))
                MainButton(stringResource(R.string.speed_start), { vm.planSpeed(measure) }, Modifier.fillMaxWidth().padding(top = 12.dp), ready && !work.running && !auto.running)
            }
        }
        if (!i?.memory.isNullOrEmpty()) Section(stringResource(R.string.speed_memory)) {
            i!!.memory.forEach { (name, bytes) -> ValueRow(name, formatBytes(bytes)) }
            SmallText(stringResource(R.string.speed_memory_note), Modifier.padding(top = 8.dp))
        }
        val large = scan?.apps.orEmpty().filter { it.installed && !it.isSystem && it.storageBytes != null }.sortedByDescending { it.storageBytes }.take(8)
        if (large.isNotEmpty()) Section(stringResource(R.string.speed_large)) {
            large.forEach { a -> ValueRow(a.label, formatBytes(a.storageBytes!!), a.lastUsed?.let { stringResource(R.string.fact_last_used, it.take(10)) }) }
        }
        Buttons { SideButton(stringResource(R.string.speed_more), { vm.go(Screen.OPTIMIZE) }) }
    }
}
