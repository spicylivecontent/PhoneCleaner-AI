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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.phonecleaner.ai.MainViewModel
import com.phonecleaner.ai.R
import com.phonecleaner.ai.scan.AppInfo
import com.phonecleaner.ai.scan.ScanResult
import java.util.Locale

@Composable
fun ScanScreen(vm: MainViewModel) {
    val scan by vm.scan.collectAsStateWithLifecycle()
    val scanning by vm.scanning.collectAsStateWithLifecycle()
    val step by vm.scanStep.collectAsStateWithLifecycle()
    val error by vm.scanError.collectAsStateWithLifecycle()
    val shellReady by vm.shellReady.collectAsStateWithLifecycle()
    val steps = stringArrayResource(R.array.scan_steps)

    Page {
        if (!shellReady) WarningText(stringResource(R.string.need_shizuku))
        if (scanning) Sign(steps.getOrElse(step) { "" }, symbol = Symbol.SCAN) { SignProgress((step + 1) / (steps.size + 1f)) }
        else Lead(stringResource(R.string.scan_intro))
        val wide = Modifier.fillMaxWidth().padding(top = 14.dp)
        if (scan == null) MainButton(stringResource(R.string.scan_start), { vm.startScan() }, wide, !scanning && shellReady, Symbol.SCAN)
        else SideButton(stringResource(R.string.scan_again), { vm.startScan() }, wide, !scanning && shellReady, Symbol.REFRESH)
        error?.let { WarningText(stringResource(R.string.error_fmt, it)) }
        scan?.let { if (!scanning) ScanSummary(it) }
    }
}

@Composable
private fun ScanSummary(s: ScanResult) {
    val apps = s.apps.filter { it.installed }
    val user = apps.filter { !it.isSystem }
    val unlocked = apps.filter { !it.locked }

    val suspicious = apps.filter { it.suspicious }
    Section(stringResource(R.string.scan_suspicious, suspicious.size), warning = suspicious.isNotEmpty()) {
        if (suspicious.isEmpty()) BodyText(stringResource(R.string.scan_suspicious_none))
        else {
            BodyText(stringResource(R.string.scan_suspicious_why))
            AppLines(suspicious)
        }
    }
    Section(stringResource(R.string.scan_summary)) {
        BodyText("${s.deviceModel} · ${s.osVersion} · Android ${s.androidVersion}\n${formatTime(s.time)}", color = look.muted)
        ValueRow(stringResource(R.string.scan_count_all), "${apps.size}")
        ValueRow(stringResource(R.string.scan_count_system), "${apps.size - user.size}")
        ValueRow(stringResource(R.string.scan_count_user), "${user.size}")
        ValueRow(stringResource(R.string.scan_count_locked), "${apps.count { it.locked }}")
        ValueRow(stringResource(R.string.scan_count_removed), "${s.apps.count { !it.installed }}")
    }

    // Closed from the start: the numbers are enough to see where to look.
    Group(stringResource(R.string.scan_found)) {
        Found(R.string.scan_admins, Symbol.ADMIN, apps.filter { it.deviceAdmin })
        Found(R.string.scan_accessibility, Symbol.ACCESS, apps.filter { it.accessibility })
        Found(R.string.scan_overlay, Symbol.OVERLAY, unlocked.filter { it.overlay })
        Found(R.string.scan_sideloaded, Symbol.SIDELOAD, user.filter { it.sideloaded })
        Found(R.string.scan_no_icon, Symbol.GHOST, user.filter { !it.hasLauncherIcon })
    }

    val topPerms = unlocked.filter { it.dangerousPerms.size >= 6 }.sortedByDescending { it.dangerousPerms.size }.take(10)
    if (topPerms.isNotEmpty()) Section(stringResource(R.string.scan_many_perms)) {
        topPerms.forEach { ValueRow(it.label, "${it.dangerousPerms.size}", it.dangerousPerms.take(6).joinToString { p -> p.lowercase().replace('_', ' ') } + "…") }
    }
    Top(R.string.scan_top_storage, apps.filter { it.storageBytes != null }, { it.storageBytes!!.toDouble() }) { formatBytes(it.storageBytes!!) }
    Top(R.string.scan_top_battery, apps.filter { (it.batteryMah ?: 0.0) > 0.0 }.distinctBy { it.uid }, { it.batteryMah!! }) { String.format(Locale.US, "%.0f mAh", it.batteryMah) }
    Top(R.string.scan_top_data, apps.filter { (it.dataBytes ?: 0L) > 0L }.distinctBy { it.uid }, { it.dataBytes!!.toDouble() }) { formatBytes(it.dataBytes!!) }
    Group(modifier = Modifier.padding(top = 26.dp)) {
        MoreRow(stringResource(R.string.scan_settings), symbol = Symbol.TUNE) {
            s.settings.forEach { (k, v) -> CommandText("${k.substringAfter(' ')} = $v", Modifier.padding(top = 4.dp)) }
        }
        if (s.warnings.isNotEmpty()) MoreRow(stringResource(R.string.scan_warnings), symbol = Symbol.INFO) {
            s.warnings.forEach { SmallText(it, Modifier.padding(top = 4.dp)) }
        }
    }
}

/** The eight that use most, with a bar that shows how they compare. */
@Composable
private fun Top(title: Int, apps: List<AppInfo>, amount: (AppInfo) -> Double, text: (AppInfo) -> String) {
    val top = apps.sortedByDescending(amount).take(8)
    if (top.isEmpty()) return
    val most = amount(top.first()).coerceAtLeast(1.0)
    Section(stringResource(title)) { top.forEach { ValueRow(it.label, text(it), part = (amount(it) / most).toFloat()) } }
}

@Composable
private fun Found(title: Int, symbol: Symbol, apps: List<AppInfo>) {
    val text = stringResource(title, apps.size)
    if (apps.isEmpty()) LineRow(text, null, symbol = symbol, enabled = false, arrow = false) { } else MoreRow(text, symbol = symbol) { AppLines(apps) }
}

@Composable
private fun AppLines(apps: List<AppInfo>) {
    apps.take(40).forEach {
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            AppIcon(it.pkg)
            Column(Modifier.weight(1f)) {
                Text(it.label, style = MaterialTheme.typography.titleMedium)
                RowText(it.pkg)
            }
        }
    }
    if (apps.size > 40) BodyText("+ ${apps.size - 40}")
}
