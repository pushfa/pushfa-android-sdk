package com.pushfa.sdk.internal

import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationManagerCompat
import androidx.work.*
import com.pushfa.sdk.PushfaLive
import java.util.concurrent.TimeUnit

/** API 23–25 have no Notification.timeoutAfter. No recurring work or network. */
internal class LiveExpiryWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val tag = inputData.getString("tag") ?: return Result.failure()
        val deadline = inputData.getLong(DEADLINE, 0)
        // A replaced worker may already be running when a new snapshot is displayed.
        synchronized(PushfaLive) {
            val posted = applicationContext.getSystemService(NotificationManager::class.java).activeNotifications
            if (!isStopped && posted.any { it.id == PushfaLive.LIVE_ID && it.tag == tag &&
                    it.notification.extras.getLong(DEADLINE) == deadline }) {
                NotificationManagerCompat.from(applicationContext).cancel(tag, PushfaLive.LIVE_ID)
            }
        }
        return Result.success()
    }

    companion object {
        const val DEADLINE = "com.pushfa.sdk.live.deadline"

        fun schedule(ctx: Context, tag: String, deadline: Long) {
            val request = OneTimeWorkRequestBuilder<LiveExpiryWorker>()
                .setInputData(workDataOf("tag" to tag, DEADLINE to deadline))
                .setInitialDelay(maxOf(0L, deadline - System.currentTimeMillis()), TimeUnit.MILLISECONDS)
                .build()
            WorkManager.getInstance(ctx).enqueueUniqueWork(tag, ExistingWorkPolicy.REPLACE, request)
        }
    }
}
