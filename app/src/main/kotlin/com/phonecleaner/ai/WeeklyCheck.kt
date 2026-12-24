package com.phonecleaner.ai

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Environment
import android.os.StatFs
import androidx.core.app.NotificationCompat
import com.phonecleaner.ai.scan.Critical
import kotlin.concurrent.thread

/**
 * Looks at the phone once a week and says something only if there is a reason to.
 * Reads package information and free space; changes nothing and uses no network.
 */
class WeeklyCheck : JobService() {
    override fun onStartJob(params: JobParameters?): Boolean {
        thread {
            runCatching { check(this) }
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters?) = true

    data class Seen(
        val pkg: String, val label: String, val fromStore: Boolean, val hasIcon: Boolean,
        val wantsOverlay: Boolean, val hasAccessibility: Boolean, val hasAdmin: Boolean,
    ) {
        /** Installed outside a store, and hides itself or asks for strong powers. */
        val suspicious get() = !fromStore && listOf(!hasIcon, wantsOverlay, hasAccessibility, hasAdmin).count { it } >= 2
    }

    companion object {
        private const val JOB_ID = 77
        private const val WEEK = 7 * 86_400_000L
        private const val CHANNEL = "weekly"
        private val STORES = setOf(
            "com.android.vending", "com.xiaomi.mipicks", "com.xiaomi.market", "com.xiaomi.discover", "com.huawei.appmarket",
            "com.sec.android.app.samsungapps", "com.amazon.venezia", "com.heytap.market", "org.fdroid.fdroid", "com.aurora.store",
        )

        fun schedule(context: Context, on: Boolean) {
            val js = context.getSystemService(JobScheduler::class.java)
            if (!on) {
                js.cancel(JOB_ID)
                return
            }
            js.schedule(
                JobInfo.Builder(JOB_ID, ComponentName(context, WeeklyCheck::class.java))
                    .setPeriodic(WEEK).setPersisted(true).setRequiresBatteryNotLow(true).build()
            )
        }

        fun isOn(context: Context) = context.getSystemService(JobScheduler::class.java).getPendingJob(JOB_ID) != null

        /** Apps the user has installed, with what matters for the judgement. */
        fun look(context: Context): List<Seen> {
            val pm = context.packageManager
            val icons = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0).map { it.activityInfo.packageName }.toSet()
            return pm.getInstalledPackages(PackageManager.GET_PERMISSIONS or PackageManager.GET_SERVICES or PackageManager.GET_RECEIVERS).mapNotNull { p ->
                val ai = p.applicationInfo ?: return@mapNotNull null
                if (ai.flags and ApplicationInfo.FLAG_SYSTEM != 0 || p.packageName == context.packageName || Critical.isCore(p.packageName)) return@mapNotNull null
                val store = runCatching { pm.getInstallSourceInfo(p.packageName).installingPackageName }.getOrNull()
                Seen(
                    p.packageName, ai.loadLabel(pm).toString(), store in STORES, p.packageName in icons,
                    "android.permission.SYSTEM_ALERT_WINDOW" in p.requestedPermissions.orEmpty(),
                    p.services.orEmpty().any { it.permission == "android.permission.BIND_ACCESSIBILITY_SERVICE" },
                    p.receivers.orEmpty().any { it.permission == "android.permission.BIND_DEVICE_ADMIN" },
                )
            }
        }

        fun check(context: Context) {
            val prefs = context.getSharedPreferences("weekly", Context.MODE_PRIVATE)
            val warned = prefs.getStringSet("warned", emptySet()).orEmpty()
            val bad = look(context).filter { it.suspicious && it.pkg !in warned }
            val fs = StatFs(Environment.getDataDirectory().path)
            val full = fs.totalBytes > 0 && fs.availableBytes.toDouble() / fs.totalBytes < 0.10
            val lines = bad.map { context.getString(R.string.weekly_app, it.label) } + if (full) listOf(context.getString(R.string.weekly_storage)) else emptyList()
            prefs.edit().putLong("last", System.currentTimeMillis()).apply()
            if (lines.isEmpty()) return
            // Each app is mentioned once, not every week.
            prefs.edit().putStringSet("warned", warned + bad.map { it.pkg }).apply()
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.weekly_title), NotificationManager.IMPORTANCE_DEFAULT))
            val open = PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            nm.notify(
                45,
                NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_launcher_foreground)
                    .setContentTitle(context.getString(R.string.weekly_title)).setContentText(lines.first())
                    .setStyle(NotificationCompat.BigTextStyle().bigText(lines.joinToString("\n"))).setContentIntent(open).setAutoCancel(true).build(),
            )
        }

        fun lastCheck(context: Context): Long = context.getSharedPreferences("weekly", Context.MODE_PRIVATE).getLong("last", 0L)
    }
}
