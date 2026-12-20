package ir.cognitivekernel.androidlog

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.work.*

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        val sim1 = prefs.getString("sim1_number", prefs.getString("owner_number", "")).orEmpty()
        val sim2 = prefs.getString("sim2_number", "").orEmpty()
        if (sim1.isBlank() && sim2.isBlank()) return
        if (prefs.getString("api_url", "").isNullOrBlank() ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED
        ) return

        val collection = PeriodicWorkRequestBuilder<CollectionWorker>(15, java.util.concurrent.TimeUnit.MINUTES).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            "missed-call-collection", ExistingPeriodicWorkPolicy.KEEP, collection
        )
        val immediate = OneTimeWorkRequestBuilder<CollectionWorker>().build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            "missed-call-collect-now", ExistingWorkPolicy.APPEND_OR_REPLACE, immediate
        )
    }
}
