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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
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

    if (ready) {
        val who = when (val uid = ShellHub.uid()) {
            2000 -> stringResource(R.string.shizuku_uid_shell)
            0 -> stringResource(R.string.shizuku_uid_root)
            else -> "uid $uid"
        }
        Sign(stringResource(if (adb == AdbState.READY) R.string.conn_ready_adb else R.string.conn_ready_shizuku)) {
            BodyText(stringResource(R.string.shizuku_runs_as, who))
        }
        Buttons { SideButton(stringResource(R.string.shizuku_test), { vm.testShell() }) }
        test?.let { CommandText(it, Modifier.padding(top = 12.dp)) }
        return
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
    val searching = adb == AdbState.SEARCHING || adb == AdbState.CONNECTING || adb == AdbState.PAIRING
    if (searching) Text(stringResource(status), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleSmall)
    else WarningText(stringResource(status))
    detail?.let { CommandText(stringResource(R.string.adb_detail_fmt, it), Modifier.padding(top = 4.dp), look.muted) }
    BodyText(stringResource(R.string.conn_howto))
    if (notifDenied) WarningText(stringResource(R.string.conn_notif_denied))
    Buttons {
        SideButton(stringResource(R.string.open_dev_options), {
            runCatching { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) }
        })
        MainButton(stringResource(R.string.conn_pair_start), { startPairing() })
        SideButton(stringResource(R.string.conn_connect), { vm.connectAdb() }, enabled = adb != AdbState.SEARCHING && adb != AdbState.CONNECTING)
    }
    LinkButton((if (manual) "▾ " else "▸ ") + stringResource(R.string.conn_manual), { manual = !manual }, Modifier.offset(x = (-10).dp).padding(top = 8.dp))
    if (manual) {
        val number = KeyboardOptions(keyboardType = KeyboardType.Number)
        BodyText(stringResource(R.string.conn_manual_info))
        Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Field(pairPort, { pairPort = it.filter(Char::isDigit).take(5) }, stringResource(R.string.conn_pair_port), Modifier.weight(1f), keyboard = number)
            Field(pairCode, { pairCode = it.filter(Char::isDigit).take(6) }, stringResource(R.string.conn_pair_code), Modifier.weight(1f), keyboard = number)
        }
        Buttons {
            SideButton(
                stringResource(R.string.conn_pair_button), { vm.pairAdb(pairPort.toInt(), pairCode) },
                enabled = pairPort.toIntOrNull() in 1..65535 && pairCode.length == 6,
            )
        }
        Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Field(connectPort, { connectPort = it.filter(Char::isDigit).take(5) }, stringResource(R.string.conn_connect_port), Modifier.weight(1f), keyboard = number)
            SideButton(stringResource(R.string.conn_connect), { vm.connectAdb(connectPort.toInt()) }, enabled = connectPort.toIntOrNull() in 1..65535)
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
        SmallText("Shizuku: " + stringResource(text), Modifier.padding(top = 12.dp))
        if (shizuku == ShizukuState.NO_PERMISSION) LinkButton(stringResource(R.string.shizuku_grant), { vm.requestShizukuPermission() })
        if (shizuku == ShizukuState.FAILED) LinkButton(stringResource(R.string.refresh), { vm.refreshShizuku() })
    }
}

@Composable
fun ConnectionScreen(vm: MainViewModel) {
    Page { ConnectionCard(vm) }
}

/** The three things that must be in place, each with one button. Everything is done on this phone. */
@Composable
fun SetupCard(vm: MainViewModel) {
    val ready by vm.shellReady.collectAsStateWithLifecycle()
    val hasKey by vm.hasApiKey.collectAsStateWithLifecycle()
    val control by vm.controlOn.collectAsStateWithLifecycle()
    val adb by vm.adbState.collectAsStateWithLifecycle()
    val agent by vm.agent.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val allDone = ready && hasKey && control

    // HyperOS/MIUI has its own switch for opening pages from the background.
    val miui = remember { Intent("miui.intent.action.APP_PERM_EDITOR").putExtra("extra_pkgname", ctx.packageName) }
    val xiaomi = remember { ctx.packageManager.resolveActivity(miui, 0) != null }

    Section(stringResource(if (allDone) R.string.setup_done else R.string.setup_title)) {
        Stop(stringResource(R.string.setup_key), if (hasKey) null else stringResource(R.string.setup_key_info), hasKey, first = true) {
            if (!hasKey) Buttons {
                MainButton(stringResource(R.string.setup_key_enter), { vm.go(Screen.SETTINGS) })
                SideButton(stringResource(R.string.setup_key_get), {
                    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://platform.claude.com/settings/keys"))) }
                })
            }
        }
        Stop(stringResource(R.string.setup_control), if (control) null else stringResource(R.string.setup_control_info), control) {
            if (!control) Buttons {
                // Only the first step that remains has the filled button.
                if (ready) StepButton(hasKey, stringResource(R.string.setup_control_direct), onClick = { vm.planEnableControl() })
                else StepButton(hasKey, stringResource(R.string.setup_control_on), onClick = {
                    runCatching { ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                })
                SideButton(stringResource(R.string.setup_control_restricted), {
                    runCatching {
                        ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")))
                    }
                })
            }
            if (xiaomi) {
                SmallText(stringResource(R.string.setup_xiaomi_info), Modifier.padding(top = 8.dp))
                Buttons { SideButton(stringResource(R.string.setup_xiaomi), { runCatching { ctx.startActivity(miui) } }) }
            }
        }
        Stop(stringResource(R.string.setup_connection), if (ready) null else stringResource(R.string.setup_connection_info), ready, last = true) {
            if (!ready) Buttons {
                StepButton(
                    hasKey && control, stringResource(R.string.setup_connection_claude),
                    hasKey && control && !agent.running && adb != AdbState.SEARCHING && adb != AdbState.CONNECTING,
                ) { vm.connectWithClaude() }
                SideButton(stringResource(R.string.setup_connection_self), { vm.go(Screen.CONNECTION) })
            } else LinkButton(stringResource(R.string.setup_connection_details), { vm.go(Screen.CONNECTION) }, Modifier.offset(x = (-10).dp))
        }
        AgentError(vm)
    }
}

/** Filled when it is this step's turn. */
@Composable
private fun StepButton(turn: Boolean, text: String, enabled: Boolean = true, onClick: () -> Unit) =
    if (turn) MainButton(text, onClick, enabled = enabled) else SideButton(text, onClick, enabled = enabled)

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
    err?.let { WarningText(errorText(it)) }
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

    if (auto.running) {
        val stage = when (auto.stage) {
            AutoStage.CONNECT -> stringResource(R.string.auto_stage_connect) + " " + agent.status
            AutoStage.SCAN -> stringResource(R.string.auto_stage_scan)
            AutoStage.RESEARCH -> stringResource(R.string.auto_stage_research, research.batchesDone, research.batchesTotal) + "  " +
                String.format(Locale.US, "$%.2f", research.usage.costUsd(model))
            AutoStage.CONTROL -> stringResource(R.string.auto_stage_control) + " " + agent.status
            else -> stringResource(R.string.auto_stage_clean, auto.planned)
        }
        Sign(stringResource(R.string.auto_title), Modifier.padding(top = 8.dp)) {
            SignProgress()
            BodyText(stage)
        }
        Buttons { SideButton(stringResource(R.string.cancel), { vm.cancelAutopilot() }, enabled = auto.stage != AutoStage.CLEAN) }
    } else Section(stringResource(R.string.auto_title)) {
        BodyText(stringResource(R.string.auto_intro))
        CheckRow(stringResource(R.string.auto_also_optimize), optimize, Modifier.padding(top = 8.dp)) { optimize = it }
        CheckRow(stringResource(R.string.auto_also_control), control && controlOn, enabled = controlOn) { control = it }
        // While something remains to be set up, that has the filled button.
        val can = hasKey && !agent.running && (ready || (control && controlOn))
        val wide = Modifier.fillMaxWidth().padding(top = 12.dp)
        if (hasKey && controlOn && ready) MainButton(stringResource(R.string.auto_start), { confirm = true }, wide, can)
        else SideButton(stringResource(R.string.auto_start), { confirm = true }, wide, can)
        if (auto.stage == AutoStage.DONE) {
            BodyText(stringResource(R.string.auto_done, auto.planned))
            if (agent.finished) BodyText(agent.summary)
        }
        auto.error?.let { WarningText(errorText(it)) }
    }

    if (confirm) AskDialog(
        stringResource(R.string.auto_confirm_title), stringResource(R.string.auto_confirm_yes),
        onYes = { confirm = false; vm.startAutopilot(optimize, control && controlOn) }, onNo = { confirm = false },
    ) {
        Text(stringResource(R.string.auto_confirm_text, String.format(Locale.US, "$%.2f", Usage.TYPICAL_BATCH.costUsd(model)), MainViewModel.BATCH_SIZE))
        if (control && controlOn) Text(stringResource(R.string.auto_confirm_control, String.format(Locale.US, "$%.2f", budget)), Modifier.padding(top = 12.dp))
    }
}
