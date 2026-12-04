package com.phonecleaner.ai.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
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

/** One button that lets the AI do the whole job inside the fixed rules. */
@Composable
fun AutopilotCard(vm: MainViewModel) {
    val ready by vm.shellReady.collectAsStateWithLifecycle()
    val hasKey by vm.hasApiKey.collectAsStateWithLifecycle()
    val auto by vm.auto.collectAsStateWithLifecycle()
    val research by vm.research.collectAsStateWithLifecycle()
    val model by vm.model.collectAsStateWithLifecycle()
    var optimize by rememberSaveable { mutableStateOf(true) }
    var confirm by rememberSaveable { mutableStateOf(false) }

    SectionCard(stringResource(R.string.auto_title)) {
        BodyText(stringResource(R.string.auto_intro))
        when {
            !ready -> BodyText(stringResource(R.string.need_shizuku))
            !hasKey -> BodyText(stringResource(R.string.research_need_key))
        }
        Row(
            Modifier.fillMaxWidth().toggleable(value = optimize, enabled = !auto.running, onValueChange = { optimize = it }).padding(top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = optimize, onCheckedChange = null, enabled = !auto.running, modifier = Modifier.padding(end = 12.dp))
            Text(stringResource(R.string.auto_also_optimize))
        }
        if (auto.running) {
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
            val stage = when (auto.stage) {
                AutoStage.SCAN -> stringResource(R.string.auto_stage_scan)
                AutoStage.RESEARCH -> stringResource(R.string.auto_stage_research, research.batchesDone, research.batchesTotal) + "  " +
                    String.format(Locale.US, "$%.2f", research.usage.costUsd(model))
                else -> stringResource(R.string.auto_stage_clean, auto.planned)
            }
            BodyText(stage)
            OutlinedButton(onClick = { vm.cancelAutopilot() }, enabled = auto.stage != AutoStage.CLEAN, modifier = Modifier.padding(top = 8.dp)) {
                Text(stringResource(R.string.cancel))
            }
        } else {
            Button(onClick = { confirm = true }, enabled = ready && hasKey, modifier = Modifier.padding(top = 8.dp)) {
                Text(stringResource(R.string.auto_start))
            }
            when (auto.stage) {
                AutoStage.DONE -> BodyText(stringResource(R.string.auto_done, auto.planned))
                AutoStage.FAILED -> Text(
                    when (auto.error) {
                        MainViewModel.ERR_SHIZUKU -> stringResource(R.string.need_shizuku)
                        MainViewModel.ERR_ROOT -> stringResource(R.string.err_root)
                        MainViewModel.KEY_UNREADABLE -> stringResource(R.string.research_need_key)
                        else -> stringResource(R.string.error_fmt, auto.error.orEmpty())
                    },
                    Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.error,
                )
                else -> {}
            }
        }
    }

    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(stringResource(R.string.auto_confirm_title)) },
        text = {
            Text(
                stringResource(
                    R.string.auto_confirm_text,
                    String.format(Locale.US, "$%.2f", Usage.TYPICAL_BATCH.costUsd(model)),
                    MainViewModel.BATCH_SIZE,
                )
            )
        },
        confirmButton = {
            Button(onClick = { confirm = false; vm.startAutopilot(optimize) }) { Text(stringResource(R.string.auto_confirm_yes)) }
        },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.cancel)) } },
    )
}
