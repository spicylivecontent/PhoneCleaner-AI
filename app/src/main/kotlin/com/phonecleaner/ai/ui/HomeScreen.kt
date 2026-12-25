package com.phonecleaner.ai.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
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
    val view = LocalView.current
    DisposableEffect(auto.running) {
        view.keepScreenOn = auto.running
        onDispose { view.keepScreenOn = false }
    }
    LifecycleResumeEffect(Unit) {
        ShizukuManager.refresh()
        // Reconnect by itself when wireless debugging is on and the phone is already paired.
        vm.connectAdb(quiet = true)
        onPauseOrDispose { }
    }
    Page {
        BodyText(stringResource(R.string.home_intro))
        SetupCard(vm)
        AutopilotCard(vm)
        Column(Modifier.padding(top = 24.dp)) {
            LineRow(stringResource(R.string.speed_title), stringResource(R.string.speed_subtitle)) { vm.go(Screen.SPEED) }
            LineRow(stringResource(R.string.files_title), stringResource(R.string.files_subtitle)) { vm.go(Screen.FILES) }
            LineRow(stringResource(R.string.step_control), stringResource(R.string.control_subtitle)) { vm.go(Screen.CONTROL) }
            val todo by vm.todo.collectAsStateWithLifecycle()
            LineRow(stringResource(R.string.todo_title), stringResource(R.string.todo_subtitle, todo.count { it.selected })) { vm.go(Screen.TODO) }
        }
        HomeSteps(vm)
        HomeRest(vm)
        SmallText(
            "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} · " + stringResource(R.string.version_fmt, BuildConfig.VERSION_NAME),
            Modifier.padding(top = 16.dp),
        )
    }
}

/** The four steps in the order they are done, as stops on one line. */
@Composable
fun HomeSteps(vm: MainViewModel) {
    val scan by vm.scan.collectAsStateWithLifecycle()
    val analyses by vm.analyses.collectAsStateWithLifecycle()
    val hasKey by vm.hasApiKey.collectAsStateWithLifecycle()
    val selected by vm.selected.collectAsStateWithLifecycle()
    val changes by vm.changes.collectAsStateWithLifecycle()
    val candidates = scan?.let { vm.researchCandidates(it) }.orEmpty()
    val known = candidates.count { it.pkg in analyses }
    val active = changes.filter { !it.reverted }
    Section(stringResource(R.string.steps_title)) {
        Stop(
            stringResource(R.string.step_scan),
            scan?.let { stringResource(R.string.scan_done_fmt, it.apps.size, formatTime(it.time)) } ?: stringResource(R.string.scan_none),
            done = scan != null, first = true, onClick = { vm.go(Screen.SCAN) },
        )
        Stop(
            stringResource(R.string.step_research),
            when {
                scan == null -> stringResource(R.string.research_need_scan)
                !hasKey -> stringResource(R.string.research_need_key)
                else -> stringResource(R.string.research_status_fmt, known, candidates.size)
            },
            done = candidates.isNotEmpty() && known == candidates.size, enabled = scan != null, onClick = { vm.go(Screen.RESEARCH) },
        )
        Stop(
            stringResource(R.string.step_list),
            if (scan == null) stringResource(R.string.research_need_scan) else stringResource(R.string.list_status_fmt, selected.size),
            done = active.any { it.kind == Ops.UNINSTALL || it.kind == Ops.DISABLE }, enabled = scan != null, onClick = { vm.go(Screen.LIST) },
        )
        Stop(
            stringResource(R.string.step_optimize), stringResource(R.string.optimize_subtitle),
            done = active.any { it.kind == Ops.SETTING || it.kind == Ops.APPOP }, last = true, onClick = { vm.go(Screen.OPTIMIZE) },
        )
    }
}

@Composable
private fun HomeRest(vm: MainViewModel) {
    val changes by vm.changes.collectAsStateWithLifecycle()
    val hasKey by vm.hasApiKey.collectAsStateWithLifecycle()
    Column(Modifier.padding(top = 16.dp)) {
        LineRow(stringResource(R.string.step_restore), stringResource(R.string.restore_status_fmt, changes.count { !it.reverted })) { vm.go(Screen.RESTORE) }
        LineRow(stringResource(R.string.step_log), stringResource(R.string.log_subtitle)) { vm.go(Screen.LOG) }
        LineRow(stringResource(R.string.settings), stringResource(if (hasKey) R.string.settings_key_saved else R.string.settings_key_missing)) { vm.go(Screen.SETTINGS) }
        WeeklyRow(vm)
    }
}

@Composable
private fun WeeklyRow(vm: MainViewModel) {
    val on by vm.weekly.collectAsStateWithLifecycle()
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) vm.setWeekly(true) }
    SwitchRow(stringResource(R.string.weekly_title), stringResource(R.string.weekly_info), on) {
        // Without notifications the check could not tell anyone what it found.
        if (it && Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS) else vm.setWeekly(it)
    }
}
