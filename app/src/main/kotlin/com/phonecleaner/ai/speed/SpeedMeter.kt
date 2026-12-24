package com.phonecleaner.ai.speed

import android.app.ActivityManager
import android.content.Context
import android.os.Environment
import android.os.PowerManager
import android.os.StatFs
import android.os.SystemClock
import com.phonecleaner.ai.scan.AppInfo
import com.phonecleaner.ai.shizuku.Shell
import com.phonecleaner.ai.shizuku.ShellHub
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Reads and times things on the phone. Changes nothing. */
class SpeedMeter(private val context: Context, private val shell: Shell = ShellHub) {

    suspend fun info(apps: List<AppInfo>): SpeedInfo = withContext(Dispatchers.IO) {
        val fs = StatFs(Environment.getDataDirectory().path)
        val ram = ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
        val labels = apps.associate { it.pkg to it.label }
        val ps = if (ShellHub.isReady()) runCatching { shell.exec("ps -A -o RSS,ARGS") }.getOrNull()?.takeIf { it.ok }?.output.orEmpty() else ""
        SpeedInfo(
            fs.availableBytes, fs.totalBytes, ram.availMem, ram.totalMem,
            (SystemClock.elapsedRealtime() / 86_400_000L).toInt(),
            context.getSystemService(PowerManager::class.java).isPowerSaveMode,
            Speed.memoryByApp(ps).filterKeys { it in labels && it != context.packageName }.entries.sortedByDescending { it.value }.take(8)
                .map { (labels[it.key] ?: it.key) to it.value },
        )
    }

    /**
     * Starts each app three times from scratch. The first start is thrown away:
     * it also loads files from storage, so counting it would make "after" look
     * better than it is.
     */
    suspend fun time(apps: List<AppInfo>): Map<String, Int> {
        val out = LinkedHashMap<String, Int>()
        for (a in apps) {
            val component = context.packageManager.getLaunchIntentForPackage(a.pkg)?.component?.flattenToShortString() ?: continue
            if (!Regex("^[A-Za-z0-9_.$]+/[A-Za-z0-9_.$]+$").matches(component)) continue
            val times = ArrayList<Int>()
            repeat(3) { i ->
                val r = runCatching { shell.exec("am start -S -W -n '$component'") }.getOrNull()
                val ms = r?.output?.let { Speed.startTime(it) }
                if (i > 0 && ms != null) times += ms
            }
            if (times.isNotEmpty()) out[a.label] = times.sum() / times.size
        }
        if (apps.isNotEmpty()) runCatching { shell.exec("am start -n ${context.packageName}/com.phonecleaner.ai.MainActivity") }
        return out
    }
}
