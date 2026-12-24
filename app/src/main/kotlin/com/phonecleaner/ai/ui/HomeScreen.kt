package com.phonecleaner.ai.ui

import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.phonecleaner.ai.BuildConfig
import com.phonecleaner.ai.MainViewModel
import com.phonecleaner.ai.R
import com.phonecleaner.ai.shizuku.ShizukuManager

@Composable
fun HomeScreen(vm: MainViewModel) {
    val auto by vm.auto.collectAsStateWithLifecycle()
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.DisposableEffect(auto.running) {
        view.keepScreenOn = auto.running
        onDispose { view.keepScreenOn = false }
    }
    LifecycleResumeEffect(Unit) {
        ShizukuManager.refresh()
        // Reconnect by itself when wireless debugging is on and the phone is already paired.
        vm.connectAdb(quiet = true)
        onPauseOrDispose { }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text(stringResource(R.string.home_intro), style = MaterialTheme.typography.bodyLarge)
        SetupCard(vm)
        AutopilotCard(vm)
        StepButton(stringResource(R.string.speed_title), stringResource(R.string.speed_subtitle)) { vm.go(com.phonecleaner.ai.Screen.SPEED) }
        StepButton(stringResource(R.string.files_title), stringResource(R.string.files_subtitle)) { vm.go(com.phonecleaner.ai.Screen.FILES) }
        StepButton(stringResource(R.string.step_control), stringResource(R.string.control_subtitle)) { vm.go(com.phonecleaner.ai.Screen.CONTROL) }
        val todo by vm.todo.collectAsStateWithLifecycle()
        StepButton(stringResource(R.string.todo_title), stringResource(R.string.todo_subtitle, todo.count { it.selected })) { vm.go(com.phonecleaner.ai.Screen.TODO) }
        HomeSteps(vm)
        WeeklyCard(vm)
        Text(
            "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} · " +
                stringResource(R.string.version_fmt, BuildConfig.VERSION_NAME),
            Modifier.padding(top = 12.dp),
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
fun HomeSteps(vm: MainViewModel) {
    val scan by vm.scan.collectAsStateWithLifecycle()
    StepButton(
        stringResource(R.string.step_scan),
        scan?.let { stringResource(R.string.scan_done_fmt, it.apps.size, formatTime(it.time)) }
            ?: stringResource(R.string.scan_none),
    ) { vm.go(com.phonecleaner.ai.Screen.SCAN) }
    val analyses by vm.analyses.collectAsStateWithLifecycle()
    val hasKey by vm.hasApiKey.collectAsStateWithLifecycle()
    val candidates = scan?.let { vm.researchCandidates(it) }.orEmpty()
    StepButton(
        stringResource(R.string.step_research),
        when {
            scan == null -> stringResource(R.string.research_need_scan)
            !hasKey -> stringResource(R.string.research_need_key)
            else -> stringResource(R.string.research_status_fmt, candidates.count { it.pkg in analyses }, candidates.size)
        },
        enabled = scan != null,
    ) { vm.go(com.phonecleaner.ai.Screen.RESEARCH) }
    HomeStepsMore(vm)
    StepButton(
        stringResource(R.string.settings),
        stringResource(if (hasKey) R.string.settings_key_saved else R.string.settings_key_missing),
    ) { vm.go(com.phonecleaner.ai.Screen.SETTINGS) }
}

@Composable
fun HomeStepsMore(vm: MainViewModel) {
    val scan by vm.scan.collectAsStateWithLifecycle()
    val selected by vm.selected.collectAsStateWithLifecycle()
    StepButton(
        stringResource(R.string.step_list),
        if (scan == null) stringResource(R.string.research_need_scan)
        else stringResource(R.string.list_status_fmt, selected.size),
        enabled = scan != null,
    ) { vm.go(com.phonecleaner.ai.Screen.LIST) }
    HomeStepsTail(vm)
}

@Composable
fun HomeStepsTail(vm: MainViewModel) {
    val changes by vm.changes.collectAsStateWithLifecycle()
    HomeStepsOptimize(vm)
    StepButton(
        stringResource(R.string.step_restore),
        stringResource(R.string.restore_status_fmt, changes.count { !it.reverted }),
    ) { vm.go(com.phonecleaner.ai.Screen.RESTORE) }
    StepButton(stringResource(R.string.step_log), stringResource(R.string.log_subtitle)) {
        vm.go(com.phonecleaner.ai.Screen.LOG)
    }
}

@Composable
fun HomeStepsOptimize(vm: MainViewModel) {
    StepButton(stringResource(R.string.step_optimize), stringResource(R.string.optimize_subtitle)) {
        vm.go(com.phonecleaner.ai.Screen.OPTIMIZE)
    }
}

@Composable
fun StepButton(title: String, subtitle: String, enabled: Boolean = true, onClick: () -> Unit) {
    androidx.compose.material3.OutlinedCard(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.padding(vertical = 4.dp).fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
fun WeeklyCard(vm: MainViewModel) {
    val on by vm.weekly.collectAsStateWithLifecycle()
    val ask = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) vm.setWeekly(true)
    }
    SectionCard(stringResource(R.string.weekly_title)) {
        BodyText(stringResource(R.string.weekly_info))
        androidx.compose.material3.Switch(checked = on, onCheckedChange = {
            // Without notifications the check could not tell anyone what it found.
            if (it && Build.VERSION.SDK_INT >= 33) ask.launch(android.Manifest.permission.POST_NOTIFICATIONS) else vm.setWeekly(it)
        })
    }
}
