package com.autobill.app.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.Operation
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.await
import com.autobill.app.AutoBillApp
import com.autobill.app.data.AppSettings
import java.time.Duration
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

class DailySummaryWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as AutoBillApp).container
        val settings = container.preferences.state.value
        if (!settings.dailySummaryEnabled) return Result.success()

        val summary = container.repository.getYesterdaySummary()
        if (settings != container.preferences.state.value) return Result.success()
        container.alertNotifier.postDailySummary(summary)
        schedule(applicationContext, settings, ExistingWorkPolicy.APPEND_OR_REPLACE).await()
        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "daily_summary"

        fun schedule(
            context: Context,
            settings: AppSettings = (context.applicationContext as AutoBillApp).container.preferences.state.value,
            policy: ExistingWorkPolicy = ExistingWorkPolicy.REPLACE
        ): Operation {
            val manager = WorkManager.getInstance(context)
            if (!settings.dailySummaryEnabled) return manager.cancelUniqueWork(WORK_NAME)

            val now = ZonedDateTime.now()
            val time = now.toLocalDate().atTime(settings.dailySummaryHour, settings.dailySummaryMinute)
            val today = time.atZone(now.zone)
            val next = if (today.isAfter(now)) today else time.plusDays(1).atZone(now.zone)
            val request = OneTimeWorkRequestBuilder<DailySummaryWorker>()
                .setInitialDelay(Duration.between(now, next).toMillis(), TimeUnit.MILLISECONDS)
                .build()
            return manager.enqueueUniqueWork(WORK_NAME, policy, request)
        }
    }
}
