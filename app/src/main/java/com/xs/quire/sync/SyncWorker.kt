package com.xs.quire.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.xs.quire.QuireApp
import java.util.concurrent.TimeUnit

class SyncWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as QuireApp
        if (app.prefs.apiBase == null) return Result.success()
        val pull = inputData.getBoolean("pull", true)
        return if (app.sync.sync(pull)) Result.success() else Result.retry()
    }

    companion object {
        private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        fun schedulePeriodic(ctx: Context) {
            val req = PeriodicWorkRequestBuilder<SyncWorker>(1, TimeUnit.HOURS)
                .setConstraints(online)
                .build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("quire-periodic", ExistingPeriodicWorkPolicy.KEEP, req)
        }

        /** Sends edits a few seconds after the user stops typing, as soon as there's a network. */
        fun schedulePush(ctx: Context) {
            val req = OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(online)
                .setInitialDelay(4, TimeUnit.SECONDS)
                .setInputData(workDataOf("pull" to false))
                .build()
            WorkManager.getInstance(ctx).enqueueUniqueWork("quire-push", ExistingWorkPolicy.REPLACE, req)
        }

        fun cancelAll(ctx: Context) = WorkManager.getInstance(ctx).cancelAllWork()
    }
}
