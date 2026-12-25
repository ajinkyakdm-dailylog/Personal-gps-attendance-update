package com.personal.attendance.v2.geofence

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.personal.attendance.v2.data.repository.AttendanceRepository
import java.util.concurrent.TimeUnit

class ExitConfirmationWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val repo = AttendanceRepository(applicationContext)
        return try {
            repo.reconcileOverduePendingExits(System.currentTimeMillis())
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    companion object {
        private fun workName(sessionId: Long): String = "exit_confirm_$sessionId"

        fun schedule(context: Context, sessionId: Long, delayMinutes: Int) {
            val req = OneTimeWorkRequestBuilder<ExitConfirmationWorker>()
                .setInitialDelay(maxOf(1, delayMinutes).toLong(), TimeUnit.MINUTES)
                .setInputData(workDataOf("session_id" to sessionId))
                .addTag("exit_confirm")
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                workName(sessionId),
                ExistingWorkPolicy.REPLACE,
                req
            )
        }

        fun cancel(context: Context, sessionId: Long) {
            WorkManager.getInstance(context.applicationContext).cancelUniqueWork(workName(sessionId))
        }
    }
}
