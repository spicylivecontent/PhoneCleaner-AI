package com.phonecleaner.ai.adb

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import com.phonecleaner.ai.App
import com.phonecleaner.ai.R
import com.phonecleaner.ai.WorkService
import com.phonecleaner.ai.data.AppDb
import com.phonecleaner.ai.data.LogEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Switches wireless debugging off a few minutes after the user has left the app.
 * A job rather than a timer, so that it happens even if the phone has closed the app.
 */
class RestJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onStartJob(params: JobParameters?): Boolean {
        if (App.instance.visible) return false
        scope.launch {
            // Something is still being done: come back later.
            val again = WorkService.busy.value || AdbManager.inProgress
            if (!again) rest(this@RestJob)
            jobFinished(params, again)
        }
        return true
    }

    override fun onStopJob(params: JobParameters?) = true

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val JOB_ID = 78
        private const val MINUTE = 60_000L

        fun schedule(context: Context) {
            context.getSystemService(JobScheduler::class.java).schedule(
                JobInfo.Builder(JOB_ID, ComponentName(context, RestJob::class.java))
                    .setMinimumLatency(2 * MINUTE).setOverrideDeadline(6 * MINUTE)
                    .setBackoffCriteria(2 * MINUTE, JobInfo.BACKOFF_POLICY_LINEAR).build()
            )
        }

        fun cancel(context: Context) = context.getSystemService(JobScheduler::class.java).cancel(JOB_ID)

        suspend fun rest(context: Context) {
            if (AdbManager.rest()) AppDb.get(context).dao().insertLog(
                LogEntity(time = System.currentTimeMillis(), command = "#", result = context.getString(R.string.log_rested), ok = true)
            )
        }
    }
}
