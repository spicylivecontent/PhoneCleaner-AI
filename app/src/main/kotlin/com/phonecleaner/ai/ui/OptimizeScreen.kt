package com.phonecleaner.ai.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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

@Composable
fun OptimizeScreen(vm: MainViewModel) {
    val scan by vm.scan.collectAsStateWithLifecycle()
    val rows by vm.rows.collectAsStateWithLifecycle()
    val changes by vm.changes.collectAsStateWithLifecycle()
    val dns by vm.dnsHost.collectAsStateWithLifecycle()
    val shellReady by vm.shellReady.collectAsStateWithLifecycle()
    var animations by rememberSaveable { mutableStateOf(false) }
    var useDns by rememberSaveable { mutableStateOf(false) }
    var overlay by rememberSaveable { mutableStateOf(false) }
    var background by rememberSaveable { mutableStateOf(false) }

    val settings = scan?.settings.orEmpty()
    fun cur(key: String) = settings["global $key"] ?: "?"
    val flagged = remember(rows) { vm.flaggedApps() }
    val active = changes.filter { !it.reverted && (it.kind == Ops.SETTING || it.kind == Ops.APPOP) }

    Page {
        Lead(stringResource(R.string.optimize_intro))
        if (!shellReady) WarningText(stringResource(R.string.need_shizuku))
        Section(stringResource(R.string.optimize_choose)) {
            CheckRow(
                stringResource(R.string.opt_animations), animations,
                under = stringResource(R.string.opt_animations_info, cur("window_animation_scale"), cur("transition_animation_scale"), cur("animator_duration_scale")),
            ) { animations = it }
            CheckRow(
                stringResource(R.string.opt_dns, dns), useDns, under = stringResource(R.string.opt_dns_info, cur("private_dns_mode"), cur("private_dns_specifier")),
            ) { useDns = it }
            CheckRow(
                stringResource(R.string.opt_overlay), overlay, under = stringResource(R.string.opt_overlay_info, flagged.count { it.overlay }),
                enabled = flagged.any { it.overlay },
            ) { overlay = it }
            CheckRow(
                stringResource(R.string.opt_background), background, under = stringResource(R.string.opt_background_info, flagged.size), enabled = flagged.isNotEmpty(),
            ) { background = it }
            MainButton(
                stringResource(R.string.optimize_review), { vm.planOptimize(animations, useDns, overlay, background) }, Modifier.fillMaxWidth().padding(top = 12.dp),
                shellReady && (animations || useDns || overlay || background), Symbol.TUNE,
            )
        }
        Group(modifier = Modifier.padding(top = 26.dp)) {
            val title = stringResource(R.string.optimize_flagged, flagged.size)
            if (flagged.isEmpty()) LineRow(title, stringResource(R.string.optimize_flagged_none), symbol = Symbol.SHIELD, color = look.good, arrow = false, enabled = false) { }
            else MoreRow(title, symbol = Symbol.WARNING) {
                flagged.take(60).forEach {
                    Row(Modifier.fillMaxWidth().padding(top = 12.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                        AppIcon(it.pkg)
                        Column(Modifier.weight(1f)) {
                            Text(it.label, style = MaterialTheme.typography.titleMedium)
                            RowText(it.pkg)
                        }
                    }
                }
            }
        }
        if (active.isNotEmpty()) Section(stringResource(R.string.optimize_active, active.size)) {
            active.take(30).forEach { BodyText(changeTitle(it)) }
            Buttons {
                SideButton(stringResource(R.string.optimize_undo_all), { vm.planRevert(active) }, symbol = Symbol.UNDO)
                SideButton(stringResource(R.string.step_restore), { vm.go(Screen.RESTORE) })
            }
        }
    }
}
