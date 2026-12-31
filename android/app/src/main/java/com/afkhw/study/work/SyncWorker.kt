package com.afkhw.study.work

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.afkhw.study.StudyApp
import com.afkhw.study.data.EposException
import java.util.concurrent.TimeUnit

/** Периодическая фоновая синхронизация с ЭПОС (WorkManager). */
class SyncWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as? StudyApp ?: return Result.success()
        val container = app.container
        if (!container.prefs.autoSync || !container.repo.hasSessionNow()) return Result.success()
        return try {
            val summary = container.repo.sync()
            when {
                summary.newMarks.isNotEmpty() -> {
                    val text = summary.newMarks.take(4).joinToString("; ") { "${it.first}: ${it.second}" }
                    Notifier.show(applicationContext, 1001, "Новая оценка", text)
                }
                summary.newHomeworks.isNotEmpty() -> {
                    val text = summary.newHomeworks.take(3).joinToString("; ") { "${it.first}: ${it.second.take(90)}" }
                    Notifier.show(applicationContext, 1002, "Новое домашнее задание", text)
                }
            }
            Result.success()
        } catch (e: EposException) {
            if (e.isAuth) Result.failure() else if (runAttemptCount < 3) Result.retry() else Result.failure()
        } catch (e: Exception) {
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }

    companion object {
        private const val WORK_NAME = "epos-periodic-sync"

        fun setEnabled(context: Context, enabled: Boolean) {
            val wm = WorkManager.getInstance(context)
            if (!enabled) {
                wm.cancelUniqueWork(WORK_NAME)
                return
            }
            val request = PeriodicWorkRequestBuilder<SyncWorker>(6, TimeUnit.HOURS)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .setBackoffCriteria(BackoffPolicy.LINEAR, 10, TimeUnit.MINUTES)
                .build()
            wm.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
        }
    }
}
