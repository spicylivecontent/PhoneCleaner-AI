package com.phonecleaner.ai

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Keeps the app alive while it works, so the user can leave it or turn to another app. */
class WorkService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.work_channel), NotificationManager.IMPORTANCE_LOW)
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.work_notification))
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        runCatching { ServiceCompat.startForeground(this, ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) }
            .onFailure { stopSelf() }
        scope.launch {
            busy.first { !it }
            ServiceCompat.stopForeground(this@WorkService, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    /** Android 15 limits how long this kind of service may run per day. */
    override fun onTimeout(startId: Int, fgsType: Int) = stopSelf()

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "work"
        private const val ID = 43
        val busy = MutableStateFlow(false)
        private const val LOCKED_ID = 44

        private const val LIST_ID = 46

        /** Claude is waiting for the user to unlock the phone. */
        fun alertLocked(context: Context, on: Boolean) = alert(context, on, LOCKED_ID, R.string.work_unlock, R.string.work_unlock_text)

        /** The autopilot's list is waiting for a yes. */
        fun alertList(context: Context, on: Boolean) = alert(context, on, LIST_ID, R.string.work_list, R.string.work_list_text)

        private fun alert(context: Context, on: Boolean, id: Int, title: Int, text: Int) {
            val nm = context.getSystemService(NotificationManager::class.java)
            if (!on) {
                nm.cancel(id)
                return
            }
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL + "_alert", context.getString(R.string.work_alerts), NotificationManager.IMPORTANCE_HIGH)
            )
            val open = PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            nm.notify(
                id,
                NotificationCompat.Builder(context, CHANNEL + "_alert")
                    .setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle(context.getString(title))
                    .setContentText(context.getString(text))
                    .setContentIntent(open)
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .build(),
            )
        }

        fun update(context: Context, working: Boolean) {
            val was = busy.value
            busy.value = working
            if (working && !was) runCatching { context.startForegroundService(Intent(context, WorkService::class.java)) }
        }
    }
}
