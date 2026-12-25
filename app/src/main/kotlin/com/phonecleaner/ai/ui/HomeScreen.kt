package com.phonecleaner.ai.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.phonecleaner.ai.BuildConfig
import com.phonecleaner.ai.MainViewModel
import com.phonecleaner.ai.R
import com.phonecleaner.ai.Screen
import com.phonecleaner.ai.ops.Ops
import com.phonecleaner.ai.shizuku.ShizukuManager

@Composable
fun HomeScreen(vm: MainViewModel) {
    val auto by vm.auto.collectAsStateWithLifecycle()
    val work by vm.work.collectAsStateWithLifecycle()
    val ready by vm.shellReady.collectAsStateWithLifecycle()
    val hasKey by vm.hasApiKey.collectAsStateWithLifecycle()
    val control by vm.controlOn.collectAsStateWithLifecycle()
    val changes by vm.changes.collectAsStateWithLifecycle()
    val todo by vm.todo.collectAsStateWithLifecycle()
    val view = LocalView.current
    DisposableEffect(auto.running) {
        view.keepScreenOn = auto.running
        onDispose { view.keepScreenOn = false }
    }
    LifecycleResumeEffect(Unit) {
        ShizukuManager.refresh()
        // Reconnect by itself when wireless debugging is on and the phone is already paired.
        vm.connectAdb(quiet = true)
        vm.loadSpeed()
        onPauseOrDispose { }
    }
    // What has just been freed should show at once.
    LaunchedEffect(work.running, auto.running) { vm.loadSpeed() }

    Page {
        if (!(ready && hasKey && control)) Lead(stringResource(R.string.home_intro))
        HomeSign(vm)
        SetupCard(vm)
        Group(stringResource(R.string.home_more)) {
            LineRow(stringResource(R.string.speed_title), stringResource(R.string.speed_subtitle), symbol = Symbol.SPEED) { vm.go(Screen.SPEED) }
            LineRow(stringResource(R.string.todo_title), stringResource(R.string.todo_subtitle, todo.count { it.selected }), symbol = Symbol.TODO) { vm.go(Screen.TODO) }
            val undoable = changes.count { !it.reverted }
            if (undoable > 0) LineRow(stringResource(R.string.step_restore), stringResource(R.string.restore_status_fmt, undoable), symbol = Symbol.UNDO) { vm.go(Screen.RESTORE) }
        }
    }
}

/** How full the phone is, and the one button that does everything. */
@Composable
private fun HomeSign(vm: MainViewModel) {
    val info by vm.speed.collectAsStateWithLifecycle()
    val auto by vm.auto.collectAsStateWithLifecycle()
    if (auto.running) return AutopilotProgress(vm)
    val i = info
    val full = i != null && i.totalStorage > 0 && i.freeStorage < i.totalStorage / 20
    Sign(null, mood = if (full) Mood.WARNING else Mood.NORMAL) {
        if (i != null && i.totalStorage > 0) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.home_free), style = MaterialTheme.typography.titleSmall, color = look.muted)
                    Text(formatBytes(i.freeStorage), style = MaterialTheme.typography.displayLarge.figures)
                }
                Text(stringResource(R.string.home_of, formatBytes(i.totalStorage)), Modifier.padding(start = 12.dp, bottom = 8.dp), style = MaterialTheme.typography.titleSmall, color = look.muted)
            }
            Meter(1f - i.freeStorage / i.totalStorage.toFloat(), Modifier.padding(top = 10.dp, bottom = 6.dp))
        }
        Autopilot(vm)
    }
}

/** Everything about the apps: what has been found, and the four steps in the order they are done. */
@Composable
fun AppsScreen(vm: MainViewModel) {
    val scan by vm.scan.collectAsStateWithLifecycle()
    val analyses by vm.analyses.collectAsStateWithLifecycle()
    val hasKey by vm.hasApiKey.collectAsStateWithLifecycle()
    val selected by vm.selected.collectAsStateWithLifecycle()
    val rows by vm.rows.collectAsStateWithLifecycle()
    val changes by vm.changes.collectAsStateWithLifecycle()
    val s = scan
    val candidates = s?.let { vm.researchCandidates(it) }.orEmpty()
    val known = candidates.count { it.pkg in analyses }
    val active = changes.filter { !it.reverted }
    val removed = active.any { it.kind == Ops.UNINSTALL || it.kind == Ops.DISABLE }
    val optimized = active.any { it.kind == Ops.SETTING || it.kind == Ops.APPOP }
    val next = when {
        s == null -> Screen.SCAN
        known < candidates.size && hasKey -> Screen.RESEARCH
        selected.isNotEmpty() -> Screen.LIST
        !optimized -> Screen.OPTIMIZE
        else -> Screen.SCAN
    }
    Page {
        val harmful = rows.count { it.group == MainViewModel.Group.MALWARE }
        Sign(
            when {
                s == null -> stringResource(R.string.scan_none)
                harmful > 0 -> pluralStringResource(R.plurals.apps_harmful, harmful, harmful)
                selected.isNotEmpty() -> stringResource(R.string.apps_can_go, selected.size)
                else -> stringResource(R.string.apps_clean)
            },
            symbol = if (s == null) Symbol.SCAN else if (harmful > 0) Symbol.MALWARE else if (selected.isNotEmpty()) Symbol.BROOM else Symbol.SHIELD,
            mood = if (harmful > 0) Mood.WARNING else if (s != null && selected.isEmpty()) Mood.GOOD else Mood.NORMAL,
        ) {
            BodyText(
                if (s == null) stringResource(R.string.scan_intro)
                else {
                    val room = rows.filter { it.app.pkg in selected }.sumOf { it.app.storageBytes ?: 0L }
                    stringResource(R.string.scan_done_fmt, s.apps.size, formatTime(s.time)) + if (room > 0) "\n" + stringResource(R.string.apps_room, formatBytes(room)) else ""
                },
                color = look.muted,
            )
            MainButton(
                stringResource(
                    when (next) {
                        Screen.SCAN -> if (s == null) R.string.apps_next_scan else R.string.scan_again
                        Screen.RESEARCH -> R.string.apps_next_research
                        Screen.LIST -> R.string.apps_next_list
                        else -> R.string.apps_next_optimize
                    }
                ),
                { vm.go(next) }, Modifier.fillMaxWidth().padding(top = 16.dp),
            )
        }
        Group(stringResource(R.string.steps_title)) {
            Step(
                1, stringResource(R.string.step_scan),
                s?.let { stringResource(R.string.scan_done_fmt, it.apps.size, formatTime(it.time)) } ?: stringResource(R.string.scan_none), done = s != null, onClick = { vm.go(Screen.SCAN) },
            )
            Step(
                2, stringResource(R.string.step_research),
                when {
                    s == null -> stringResource(R.string.research_need_scan)
                    !hasKey -> stringResource(R.string.research_need_key)
                    else -> stringResource(R.string.research_status_fmt, known, candidates.size)
                },
                done = candidates.isNotEmpty() && known == candidates.size, enabled = s != null, onClick = { vm.go(Screen.RESEARCH) },
            )
            Step(
                3, stringResource(R.string.step_list), if (s == null) stringResource(R.string.research_need_scan) else stringResource(R.string.list_status_fmt, selected.size),
                done = removed, enabled = s != null, onClick = { vm.go(Screen.LIST) },
            )
            Step(4, stringResource(R.string.step_optimize), stringResource(R.string.optimize_subtitle), done = optimized, onClick = { vm.go(Screen.OPTIMIZE) })
        }
    }
}

/** What one seldom needs, gathered in one place. */
@Composable
fun MoreScreen(vm: MainViewModel) {
    val changes by vm.changes.collectAsStateWithLifecycle()
    val hasKey by vm.hasApiKey.collectAsStateWithLifecycle()
    val ready by vm.shellReady.collectAsStateWithLifecycle()
    Page {
        Group(modifier = Modifier.padding(top = 8.dp)) {
            LineRow(stringResource(R.string.step_restore), stringResource(R.string.restore_status_fmt, changes.count { !it.reverted }), symbol = Symbol.UNDO) { vm.go(Screen.RESTORE) }
            LineRow(stringResource(R.string.step_log), stringResource(R.string.log_subtitle), symbol = Symbol.LOG) { vm.go(Screen.LOG) }
        }
        Group(modifier = Modifier.padding(top = 14.dp)) { WeeklyRow(vm) }
        Group(modifier = Modifier.padding(top = 14.dp)) {
            LineRow(stringResource(R.string.conn_title), stringResource(if (ready) R.string.more_connected else R.string.adb_idle), symbol = Symbol.PLUG, color = if (ready) look.good else look.warning) { vm.go(Screen.CONNECTION) }
            LineRow(stringResource(R.string.settings), stringResource(if (hasKey) R.string.settings_key_saved else R.string.settings_key_missing), symbol = Symbol.SETTINGS) { vm.go(Screen.SETTINGS) }
        }
        SmallText(
            "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} · " + stringResource(R.string.version_fmt, BuildConfig.VERSION_NAME),
            Modifier.padding(top = 20.dp),
        )
    }
}

@Composable
private fun WeeklyRow(vm: MainViewModel) {
    val on by vm.weekly.collectAsStateWithLifecycle()
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) vm.setWeekly(true) }
    SwitchRow(stringResource(R.string.weekly_title), stringResource(R.string.weekly_info), on, Symbol.CLOCK) {
        // Without notifications the check could not tell anyone what it found.
        if (it && Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS) else vm.setWeekly(it)
    }
}
