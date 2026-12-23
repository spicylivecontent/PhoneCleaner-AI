package com.phonecleaner.ai.adb

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import androidx.core.app.ServiceCompat
import com.phonecleaner.ai.MainActivity
import com.phonecleaner.ai.R
import io.github.muntashirakon.adb.android.AdbMdns
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Lets the user type the pairing code into a notification while the system's
 * pairing dialog stays open (it closes as soon as you leave that screen).
 * Runs for a few minutes at most.
 */
class PairingService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var port: Deferred<Int?>? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_REPLY -> {
                val code = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(KEY_CODE)?.toString().orEmpty()
                onCode(code.filter { it.isDigit() })
            }
            ACTION_STOP -> finish()
            else -> begin()
        }
        return START_NOT_STICKY
    }

    private fun begin() {
        show(getString(R.string.pair_notif_waiting), withInput = true, foreground = true)
        if (port == null) port = scope.async { AdbManager.discover(AdbMdns.SERVICE_TYPE_TLS_PAIRING, 170_000) }
    }

    private fun onCode(code: String) {
        if (code.length != 6) {
            show(getString(R.string.pair_notif_bad_code), withInput = true, foreground = true)
            return
        }
        show(getString(R.string.pair_notif_working), withInput = false, foreground = true)
        scope.launch {
            // If the service was restarted there is no search running yet: start one now.
            val search = port ?: async { AdbManager.discover(AdbMdns.SERVICE_TYPE_TLS_PAIRING, 15_000) }
            val found = withTimeoutOrNull(15_000) { search.await() }
            if (found == null) {
                port = null
                show(getString(R.string.pair_notif_no_port), withInput = true, foreground = true)
                begin()
                return@launch
            }
            if (AdbManager.pair(found, code)) {
                show(getString(R.string.pair_notif_done), withInput = false, foreground = false)
                finish(keepNotification = true)
            } else {
                port = null
                val why = AdbManager.detail.value.orEmpty()
                show(getString(R.string.pair_notif_failed, why), withInput = true, foreground = true)
                begin()
            }
        }
    }

    private fun finish(keepNotification: Boolean = false) {
        ServiceCompat.stopForeground(
            this,
            if (keepNotification) ServiceCompat.STOP_FOREGROUND_DETACH else ServiceCompat.STOP_FOREGROUND_REMOVE,
        )
        stopSelf()
    }

    override fun onTimeout(startId: Int) = finish()

    override fun onDestroy() {
        if (!AdbManager.inProgress) AdbManager.autoPair = false
        scope.cancel()
        super.onDestroy()
    }

    private fun show(text: String, withInput: Boolean, foreground: Boolean) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.pair_channel), NotificationManager.IMPORTANCE_HIGH)
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(getString(R.string.pair_notif_title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setOnlyAlertOnce(false)
            .setOngoing(foreground)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
        if (withInput) {
            val reply = PendingIntent.getService(
                this, 1, Intent(this, PairingService::class.java).setAction(ACTION_REPLY),
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val input = RemoteInput.Builder(KEY_CODE).setLabel(getString(R.string.pair_notif_hint)).build()
            builder.addAction(
                NotificationCompat.Action.Builder(0, getString(R.string.pair_notif_action), reply)
                    .addRemoteInput(input).setAllowGeneratedReplies(false).build()
            )
            val stop = PendingIntent.getService(
                this, 2, Intent(this, PairingService::class.java).setAction(ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            builder.addAction(0, getString(R.string.cancel), stop)
        }
        val notification = builder.build()
        if (foreground) {
            val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE else 0
            runCatching { ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type) }
                .onFailure { nm.notify(NOTIFICATION_ID, notification) }
        } else {
            nm.notify(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        private const val CHANNEL = "pairing"
        private const val NOTIFICATION_ID = 42
        private const val KEY_CODE = "code"
        private const val ACTION_REPLY = "com.phonecleaner.ai.PAIR_REPLY"
        private const val ACTION_STOP = "com.phonecleaner.ai.PAIR_STOP"

        fun start(context: Context) {
            context.startForegroundService(Intent(context, PairingService::class.java))
        }
    }
}
