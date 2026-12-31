package com.example.overlay

import android.app.job.JobParameters
import android.app.job.JobService
import android.util.Log

/**
 * OS-endorsed periodic JobService that keeps Dolphin AI's 24/7 foreground overlay service
 * and NotificationListener bound across deep Doze, OEM idle killers, and device reboots.
 */
class DolphinKeepAliveJobService : JobService() {

    override fun onStartJob(params: JobParameters?): Boolean {
        Log.i(TAG, "Keep-alive job running — verifying Dolphin 24/7 health")
        runCatching {
            DolphinAlwaysOnHelper.ensureRunning(applicationContext)
            if (!DolphinNotificationListener.isConnected()) {
                DolphinNotificationListener.requestListenerRebind(applicationContext)
            }
            if (
                com.example.data.AppSettingsStore(applicationContext).current().autoReplyWhileAwayEnabled &&
                DolphinNotificationListener.isConnected()
            ) {
                DolphinNotificationListener.triggerActiveInboxScan(captureNonReplyable = false)
            }
        }.onFailure { err ->
            Log.w(TAG, "Keep-alive job encountered error", err)
        }
        jobFinished(params, false)
        return false
    }

    override fun onStopJob(params: JobParameters?): Boolean {
        return true
    }

    companion object {
        private const val TAG = "DolphinKeepAliveJob"
    }
}
