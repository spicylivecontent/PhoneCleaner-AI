package com.phonecleaner.ai.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.phonecleaner.ai.MainViewModel
import com.phonecleaner.ai.R
import com.phonecleaner.ai.ops.Ops

@Composable
private fun planLabel(p: com.phonecleaner.ai.ops.Planned): String = when (p.kind) {
    Ops.CACHE -> stringResource(R.string.speed_cache)
    Ops.COMPILE -> stringResource(R.string.speed_compile, p.label)
    Ops.BUCKET -> stringResource(R.string.speed_bucket, p.label)
    else -> p.label
}

/** Confirmation and progress dialogs shared by cleaning, optimisation and restore. */
@Composable
fun PlanDialogs(vm: MainViewModel) {
    val plan by vm.pendingPlan.collectAsStateWithLifecycle()
    val work by vm.work.collectAsStateWithLifecycle()
    val auto by vm.auto.collectAsStateWithLifecycle()
    val left by vm.planLeftOut.collectAsStateWithLifecycle()

    if (auto.stage == MainViewModel.AutoStage.APPROVE) plan?.let { p ->
        val kept = p.filterNot { it in left }
        val removals = kept.count { it.kind == Ops.UNINSTALL }
        AskDialog(stringResource(R.string.auto_list_title), stringResource(if (kept.isEmpty()) R.string.auto_list_none else R.string.confirm_yes), { vm.confirmPlan() }, { vm.cancelPlan() }, onDismiss = {}, symbol = Symbol.LIST) {
            Text(stringResource(R.string.auto_list_text))
            if (removals > 0) Text(stringResource(R.string.confirm_removals_fmt, removals), Modifier.padding(top = 8.dp))
            if (kept.size > removals) Text(stringResource(R.string.confirm_changes_fmt, kept.size - removals), Modifier.padding(top = 8.dp))
            for ((heading, part) in listOf(R.string.auto_list_apps to p.filter { it.kind == Ops.UNINSTALL }, R.string.auto_list_changes to p.filter { it.kind != Ops.UNINSTALL })) if (part.isNotEmpty()) {
                DialogHeading(stringResource(heading))
                part.forEach { CheckRow(planLabel(it), it !in left, under = it.command) { on -> vm.keepInPlan(it, on) } }
            }
        }
    } else plan?.let { p ->
        val removals = p.count { it.kind == Ops.UNINSTALL }
        AskDialog(stringResource(R.string.confirm_title), stringResource(R.string.confirm_yes), { vm.confirmPlan() }, { vm.cancelPlan() }, symbol = Symbol.LIST) {
            Text(stringResource(R.string.confirm_intro))
            if (removals > 0) Text(stringResource(R.string.confirm_removals_fmt, removals), Modifier.padding(top = 8.dp))
            if (p.size > removals) Text(stringResource(R.string.confirm_changes_fmt, p.size - removals), Modifier.padding(top = 8.dp))
            DialogHeading(stringResource(R.string.confirm_commands))
            p.forEach {
                Text(planLabel(it), Modifier.padding(top = 10.dp), style = MaterialTheme.typography.titleSmall)
                CommandText(it.command)
                if (it.kind == Ops.UNINSTALL) SmallText(
                    stringResource(if (it.detail == "user") R.string.confirm_fallback_user else R.string.confirm_fallback, it.target)
                )
            }
        }
    }

    val revert by vm.pendingRevert.collectAsStateWithLifecycle()
    revert?.let { list ->
        AskDialog(stringResource(R.string.restore_all_title), stringResource(R.string.confirm_yes), { vm.confirmRevert() }, { vm.cancelRevert() }, symbol = Symbol.UNDO) {
            Text(stringResource(R.string.restore_all_text, list.size))
            DialogHeading(stringResource(R.string.confirm_commands))
            list.forEach {
                Text(changeTitle(it), Modifier.padding(top = 10.dp), style = MaterialTheme.typography.titleSmall)
                CommandText(Ops.revertCommand(it))
            }
        }
    }

    if (work.visible) AskDialog(
        stringResource(if (!work.running) R.string.control_done else if (work.restoring) R.string.work_restoring else R.string.work_title), stringResource(R.string.ok),
        onYes = { vm.dismissWork() }, onNo = null, onDismiss = { vm.dismissWork() }, ready = !work.running, symbol = if (work.running) Symbol.TIMER else if (work.error != null || work.failed.isNotEmpty()) Symbol.WARNING else Symbol.CHECK,
        color = if (work.running) look.line else if (work.error != null || work.failed.isNotEmpty()) look.warning else look.good,
    ) {
        if (work.error == MainViewModel.ERR_SHIZUKU) WarningText(stringResource(R.string.need_shizuku))
        else if (work.error == MainViewModel.ERR_ROOT) WarningText(stringResource(R.string.err_root))
        else {
            if (work.total > 0) Meter(work.done / work.total.toFloat())
            Text(stringResource(R.string.work_progress_fmt, work.done, work.total, work.succeeded), Modifier.padding(top = 8.dp))
            if (work.measuring) Text(stringResource(R.string.speed_measuring), Modifier.padding(top = 8.dp))
            work.freedBytes?.let { Text(stringResource(R.string.speed_freed, formatBytes(it)), Modifier.padding(top = 10.dp), style = MaterialTheme.typography.headlineMedium, color = look.good) }
            if (!work.running && work.timings.isNotEmpty()) {
                DialogHeading(stringResource(R.string.speed_timings))
                work.timings.forEach { t -> Text("${t.label}: ${t.before} → ${t.after ?: "?"} ms") }
                SmallText(stringResource(R.string.speed_timings_note))
            }
            work.backupPath?.let { SmallText(stringResource(R.string.work_backup_fmt, it), Modifier.padding(top = 8.dp)) }
            if (work.disabledInstead.isNotEmpty()) {
                DialogHeading(stringResource(R.string.work_disabled))
                work.disabledInstead.forEach { SmallText("• $it") }
            }
            if (work.failed.isNotEmpty()) {
                WarningText(stringResource(R.string.work_failed))
                work.failed.forEach { SmallText("• $it") }
                SmallText(stringResource(R.string.work_failed_hint), Modifier.padding(top = 4.dp))
            }
            work.error?.let { WarningText(stringResource(R.string.error_fmt, it)) }
            if (!work.running && !work.restoring) Text(stringResource(R.string.work_undo_hint), Modifier.padding(top = 8.dp))
        }
    }
}

@Composable
private fun DialogHeading(text: String) = Text(text, Modifier.padding(top = 14.dp), style = MaterialTheme.typography.titleMedium, color = look.line)
