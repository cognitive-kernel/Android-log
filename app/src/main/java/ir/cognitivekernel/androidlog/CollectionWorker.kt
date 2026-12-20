package ir.cognitivekernel.androidlog

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.BackoffPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

class CollectionWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            CallLogScanner(applicationContext).collect()
            SyncDiagnostics.log(applicationContext, "بررسی گزارش تماس گوشی انجام شد.")

            // Each scan requests a sync. KEEP avoids cancelling an upload already in progress;
            // a later scan can enqueue another attempt if the call-log row appeared afterward.
            val syncRequest = OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(applicationContext).enqueueUniqueWork(
                "missed-call-sync-now", ExistingWorkPolicy.KEEP, syncRequest
            )
            Result.success()
        } catch (e: Exception) {
            SyncDiagnostics.log(
                applicationContext,
                "جمع‌آوری تماس از گزارش گوشی ناموفق بود: ${e.javaClass.simpleName}: ${e.message ?: "بدون جزئیات"}"
            )
            Result.retry()
        }
    }
}
