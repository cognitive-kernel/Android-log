package ir.cognitivekernel.androidlog

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

/**
 * Receives the system phone-state broadcast even when the app UI is not open.
 * Collection is delayed briefly so the phone app can finish writing the call
 * into Android's call-log provider before the worker reads it.
 */
class CallStateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return
        if (intent.getStringExtra(TelephonyManager.EXTRA_STATE) != TelephonyManager.EXTRA_STATE_IDLE) return

        val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        if (prefs.getString("owner_number", "").isNullOrBlank() ||
            prefs.getString("api_url", "").isNullOrBlank() ||
            prefs.getString("api_token", "").isNullOrBlank()
        ) return

        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED
        ) return

        val request = OneTimeWorkRequestBuilder<CollectionWorker>()
            .setInitialDelay(5, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            "missed-call-collect-now",
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            request
        )
    }
}