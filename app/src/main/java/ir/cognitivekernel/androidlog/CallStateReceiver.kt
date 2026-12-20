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
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit

/**
 * Schedules repeated call-log reads after Android reports that a call has ended.
 * The final read triggers the server sync after the call-log provider has had time to persist the row.
 */
class CallStateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return
        if (intent.getStringExtra(TelephonyManager.EXTRA_STATE) != TelephonyManager.EXTRA_STATE_IDLE) return

        SyncDiagnostics.log(context, "رویداد پایان تماس دریافت شد؛ جمع‌آوری و ارسال خودکار زمان‌بندی شد.")

        val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        val sim1 = prefs.getString("sim1_number", prefs.getString("owner_number", "")).orEmpty()
        val sim2 = prefs.getString("sim2_number", "").orEmpty()
        if (sim1.isBlank() && sim2.isBlank()) {
            SyncDiagnostics.log(context, "ارسال خودکار انجام نشد؛ شماره هیچ سیم‌کارتی تنظیم نشده است.")
            return
        }
        if (prefs.getString("api_url", "").isNullOrBlank() || prefs.getString("api_token", "").isNullOrBlank()) {
            SyncDiagnostics.log(context, "ارسال خودکار انجام نشد؛ تنظیمات سرور یا کلید API ناقص است.")
            return
        }

        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED
        ) {
            SyncDiagnostics.log(context, "ارسال خودکار انجام نشد؛ مجوز گزارش تماس یا وضعیت سیم‌کارت‌ها موجود نیست.")
            return
        }

        // The call-log provider may publish the completed call a little after PHONE_STATE becomes IDLE.
        // Perform short follow-up scans; only the last scan starts the network sync to avoid cancelling it.
        val requests = listOf(
            2L to false,
            3L to false,
            5L to false,
            10L to true
        ).map { (delaySeconds, syncAfterCollection) ->
            OneTimeWorkRequestBuilder<CollectionWorker>()
                .setInitialDelay(delaySeconds, TimeUnit.SECONDS)
                .setInputData(workDataOf("sync_after_collection" to syncAfterCollection))
                .build()
        }

        WorkManager.getInstance(context).beginUniqueWork(
            "missed-call-collect-now",
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            *requests.toTypedArray()
        ).enqueue()
    }
}
