package ir.cognitivekernel.androidlog

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.*

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        val collection = PeriodicWorkRequestBuilder<CollectionWorker>(15, java.util.concurrent.TimeUnit.MINUTES).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            "missed-call-collection", ExistingPeriodicWorkPolicy.KEEP, collection
        )
        val immediate = OneTimeWorkRequestBuilder<CollectionWorker>().build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            "missed-call-collect-now", ExistingWorkPolicy.KEEP, immediate
        )
    }
}