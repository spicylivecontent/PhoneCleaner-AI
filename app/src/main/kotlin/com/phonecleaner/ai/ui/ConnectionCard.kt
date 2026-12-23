package com.phonecleaner.ai.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.phonecleaner.ai.MainViewModel
import com.phonecleaner.ai.MainViewModel.AutoStage
import com.phonecleaner.ai.R
import com.phonecleaner.ai.Screen
import com.phonecleaner.ai.adb.AdbManager
import com.phonecleaner.ai.adb.AdbState
import com.phonecleaner.ai.adb.PairingService
import com.phonecleaner.ai.ai.Usage
import com.phonecleaner.ai.shizuku.ShellHub
import com.phonecleaner.ai.shizuku.ShizukuState
import java.util.Locale

/** Shows whether the app can run commands on the phone, and how to get there. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConnectionCard(vm: MainViewModel) {
    val ready by vm.shellReady.collectAsStateWithLifecycle()
    val adb by vm.adbState.collectAsStateWithLifecycle()
    val detail by vm.adbDetail.collectAsStateWithLifecycle()
    val shizuku by vm.shizukuState.collectAsStateWithLifecycle()
    val test by vm.shellTest.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    var manual by rememberSaveable { mutableStateOf(false) }
    var pairPort by rememberSaveable { mutableStateOf("") }
    var pairCode by rememberSaveable { mutableStateOf("") }
    var connectPort by rememberSaveable { mutableStateOf("") }
    var notifDenied by rememberSaveable { mutableStateOf(false) }

    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) runCatching { PairingService.start(ctx) } else {
            notifDenied = true
            manual = true
        }
    }
    fun startPairing() {
        AdbManager.autoPair = true
        val needsAsk = Build.VERSION.SDK_INT >= 33 &&
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (needsAsk) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        else runCatching { PairingService.start(ctx) }.onFailure { manual = true }
    }

    SectionCard(
        title = stringResource(R.string.conn_title),
        container = if (ready) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.errorContainer,
    ) {
        if (ready) {
            BodyText(stringResource(if (adb == AdbState.READY) R.string.conn_ready_adb else R.string.conn_ready_shizuku))
            val who = when (val uid = ShellHub.uid()) {
                2000 -> stringResource(R.string.shizuku_uid_shell)
                0 -> stringResource(R.string.shizuku_uid_root)
                else -> "uid $uid"
            }
            BodyText(stringResource(R.string.shizuku_runs_as, who))
            OutlinedButton(onClick = { vm.testShell() }, modifier = Modifier.padding(top = 8.dp)) {
                Text(stringResource(R.string.shizuku_test))
            }
            test?.let {
                Text(it, Modifier.padding(top = 8.dp), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
            }
            return@SectionCard
        }

        val status = when (adb) {
            AdbState.IDLE -> R.string.adb_idle
            AdbState.SEARCHING -> R.string.adb_searching
            AdbState.NOT_FOUND -> R.string.adb_not_found
            AdbState.NEEDS_PAIRING -> R.string.adb_needs_pairing
            AdbState.CONNECTING -> R.string.adb_connecting
            AdbState.PAIRING -> R.string.adb_pairing
            AdbState.READY -> R.string.conn_ready_adb
            AdbState.ERROR -> R.string.adb_error
        }
        Text(stringResource(status), Modifier.padding(top = 6.dp), style = MaterialTheme.typography.titleSmall)
        detail?.let {
            Text(
                stringResource(R.string.adb_detail_fmt, it), Modifier.padding(top = 4.dp),
                fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall,
            )
        }
        BodyText(stringResource(R.string.conn_howto))
        if (notifDenied) BodyText(stringResource(R.string.conn_notif_denied))
        FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                runCatching { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) }
            }) { Text(stringResource(R.string.open_dev_options)) }
            Button(onClick = { startPairing() }) { Text(stringResource(R.string.conn_pair_start)) }
            Button(onClick = { vm.connectAdb() }, enabled = adb != AdbState.SEARCHING && adb != AdbState.CONNECTING) {
                Text(stringResource(R.string.conn_connect))
            }
        }
        TextButton(onClick = { manual = !manual }) {
            Text((if (manual) "▾ " else "▸ ") + stringResource(R.string.conn_manual))
        }
        if (manual) {
            BodyText(stringResource(R.string.conn_manual_info))
            Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    pairPort, { pairPort = it.filter(Char::isDigit).take(5) },
                    label = { Text(stringResource(R.string.conn_pair_port)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    pairCode, { pairCode = it.filter(Char::isDigit).take(6) },
                    label = { Text(stringResource(R.string.conn_pair_code)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f),
                )
            }
            Button(
                onClick = { vm.pairAdb(pairPort.toInt(), pairCode) },
                enabled = pairPort.toIntOrNull() in 1..65535 && pairCode.length == 6,
                modifier = Modifier.padding(top = 4.dp),
            ) { Text(stringResource(R.string.conn_pair_button)) }
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    connectPort, { connectPort = it.filter(Char::isDigit).take(5) },
                    label = { Text(stringResource(R.string.conn_connect_port)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f),
                )
                Button(onClick = { vm.connectAdb(connectPort.toInt()) }, enabled = connectPort.toIntOrNull() in 1..65535) {
                    Text(stringResource(R.string.conn_connect))
                }
            }
        }

        // Shizuku is only an alternative: mention it when it is installed.
        if (shizuku != ShizukuState.NOT_INSTALLED) {
            val text = when (shizuku) {
                ShizukuState.NOT_RUNNING -> R.string.shizuku_not_running
                ShizukuState.NO_PERMISSION -> R.string.shizuku_no_permission
                ShizukuState.CONNECTING -> R.string.shizuku_connecting
                ShizukuState.FAILED -> R.string.shizuku_failed
                else -> R.string.shizuku_ready
            }
            Text(
                "Shizuku: " + stringResource(text), Modifier.padding(top = 8.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (shizuku == ShizukuState.NO_PERMISSION) TextButton(onClick = { vm.requestShizukuPermission() }) {
                Text(stringResource(R.string.shizuku_grant))
            }
            if (shizuku == ShizukuState.FAILED) TextButton(onClick = { vm.refreshShizuku() }) {
                Text(stringResource(R.string.refresh))
            }
        }
    }
}

@Composable
fun ConnectionScreen(vm: MainViewModel) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) { ConnectionCard(vm) }
}

/** The three things that must be in place, each with one button. Everything is done on this phone. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SetupCard(vm: MainViewModel) {
    val ready by vm.shellReady.collectAsStateWithLifecycle()
    val hasKey by vm.hasApiKey.collectAsStateWithLifecycle()
    val control by vm.controlOn.collectAsStateWithLifecycle()
    val adb by vm.adbState.collectAsStateWithLifecycle()
    val agent by vm.agent.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val allDone = ready && hasKey && control

    SectionCard(
        stringResource(if (allDone) R.string.setup_done else R.string.setup_title),
        container = if (allDone) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer,
    ) {
        SetupRow(hasKey, stringResource(R.string.setup_key), if (hasKey) null else stringResource(R.string.setup_key_info))
        if (!hasKey) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { vm.go(Screen.SETTINGS) }) { Text(stringResource(R.string.setup_key_enter)) }
            OutlinedButton(onClick = {
                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://platform.claude.com/settings/keys"))) }
            }) { Text(stringResource(R.string.setup_key_get)) }
        }

        SetupRow(control, stringResource(R.string.setup_control), if (control) null else stringResource(R.string.setup_control_info))
        if (!control) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (ready) Button(onClick = { vm.planEnableControl() }) { Text(stringResource(R.string.setup_control_direct)) }
            else Button(onClick = {
                runCatching { ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            }) { Text(stringResource(R.string.setup_control_on)) }
            OutlinedButton(onClick = {
                runCatching {
                    ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")))
                }
            }) { Text(stringResource(R.string.setup_control_restricted)) }
        }
        // HyperOS/MIUI has its own switch for opening pages from the background.
        val miui = remember { Intent("miui.intent.action.APP_PERM_EDITOR").putExtra("extra_pkgname", ctx.packageName) }
        val xiaomi = remember { ctx.packageManager.resolveActivity(miui, 0) != null }
        if (xiaomi) {
            Text(stringResource(R.string.setup_xiaomi_info), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = { runCatching { ctx.startActivity(miui) } }) { Text(stringResource(R.string.setup_xiaomi)) }
        }

        SetupRow(ready, stringResource(R.string.setup_connection), if (ready) null else stringResource(R.string.setup_connection_info))
        if (!ready) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { vm.connectWithClaude() },
                enabled = hasKey && control && !agent.running && adb != AdbState.SEARCHING && adb != AdbState.CONNECTING,
            ) { Text(stringResource(R.string.setup_connection_claude)) }
            OutlinedButton(onClick = { vm.go(Screen.CONNECTION) }) { Text(stringResource(R.string.setup_connection_self)) }
        } else TextButton(onClick = { vm.go(Screen.CONNECTION) }) { Text(stringResource(R.string.setup_connection_details)) }
        AgentError(vm)
    }
}

@Composable
private fun SetupRow(done: Boolean, title: String, info: String?) {
    Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.Top) {
        Text(if (done) "✓" else "○", Modifier.padding(end = 10.dp), style = MaterialTheme.typography.titleMedium)
        Column {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (info != null) Text(info, Modifier.padding(top = 2.dp, bottom = 4.dp), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
fun errorText(code: String): String = when (code) {
    MainViewModel.ERR_SHIZUKU -> stringResource(R.string.need_shizuku)
    MainViewModel.ERR_ROOT -> stringResource(R.string.err_root)
    MainViewModel.ERR_CONTROL -> stringResource(R.string.err_control)
    MainViewModel.KEY_UNREADABLE -> stringResource(R.string.research_need_key)
    else -> stringResource(R.string.error_fmt, code)
}

@Composable
fun AgentError(vm: MainViewModel) {
    val err by vm.controlError.collectAsStateWithLifecycle()
    err?.let { Text(errorText(it), Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.error) }
}

/** One button that lets the AI do the whole job inside the fixed rules. */
@Composable
fun AutopilotCard(vm: MainViewModel) {
    val ready by vm.shellReady.collectAsStateWithLifecycle()
    val hasKey by vm.hasApiKey.collectAsStateWithLifecycle()
    val controlOn by vm.controlOn.collectAsStateWithLifecycle()
    val auto by vm.auto.collectAsStateWithLifecycle()
    val agent by vm.agent.collectAsStateWithLifecycle()
    val research by vm.research.collectAsStateWithLifecycle()
    val model by vm.model.collectAsStateWithLifecycle()
    val budget by vm.budget.collectAsStateWithLifecycle()
    var optimize by rememberSaveable { mutableStateOf(true) }
    var control by rememberSaveable { mutableStateOf(true) }
    var confirm by rememberSaveable { mutableStateOf(false) }

    SectionCard(stringResource(R.string.auto_title)) {
        BodyText(stringResource(R.string.auto_intro))
        AutoOption(optimize, !auto.running, stringResource(R.string.auto_also_optimize)) { optimize = it }
        AutoOption(control && controlOn, !auto.running && controlOn, stringResource(R.string.auto_also_control)) { control = it }
        if (auto.running) {
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
            val stage = when (auto.stage) {
                AutoStage.CONNECT -> stringResource(R.string.auto_stage_connect) + " " + agent.status
                AutoStage.SCAN -> stringResource(R.string.auto_stage_scan)
                AutoStage.RESEARCH -> stringResource(R.string.auto_stage_research, research.batchesDone, research.batchesTotal) + "  " +
                    String.format(Locale.US, "$%.2f", research.usage.costUsd(model))
                AutoStage.CONTROL -> stringResource(R.string.auto_stage_control) + " " + agent.status
                else -> stringResource(R.string.auto_stage_clean, auto.planned)
            }
            BodyText(stage)
            OutlinedButton(onClick = { vm.cancelAutopilot() }, enabled = auto.stage != AutoStage.CLEAN, modifier = Modifier.padding(top = 8.dp)) {
                Text(stringResource(R.string.cancel))
            }
        } else {
            Button(
                onClick = { confirm = true },
                enabled = hasKey && !agent.running && (ready || (control && controlOn)),
                modifier = Modifier.padding(top = 8.dp),
            ) { Text(stringResource(R.string.auto_start)) }
            when (auto.stage) {
                AutoStage.DONE -> {
                    BodyText(stringResource(R.string.auto_done, auto.planned))
                    if (agent.finished) BodyText(agent.summary)
                }
                else -> {}
            }
            auto.error?.let { Text(errorText(it), Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.error) }
        }
    }

    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(stringResource(R.string.auto_confirm_title)) },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                Text(
                    stringResource(
                        R.string.auto_confirm_text,
                        String.format(Locale.US, "$%.2f", Usage.TYPICAL_BATCH.costUsd(model)),
                        MainViewModel.BATCH_SIZE,
                    )
                )
                if (control && controlOn) Text(
                    stringResource(R.string.auto_confirm_control, String.format(Locale.US, "$%.2f", budget)),
                    Modifier.padding(top = 12.dp),
                )
            }
        },
        confirmButton = {
            Button(onClick = { confirm = false; vm.startAutopilot(optimize, control && controlOn) }) { Text(stringResource(R.string.auto_confirm_yes)) }
        },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun AutoOption(checked: Boolean, enabled: Boolean, text: String, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(value = checked, enabled = enabled, onValueChange = onChange).padding(top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null, enabled = enabled, modifier = Modifier.padding(end = 12.dp))
        Text(text)
    }
}
