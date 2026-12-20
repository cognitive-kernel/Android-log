package ir.cognitivekernel.androidlog

import android.content.Context
import android.content.pm.PackageManager
import android.provider.CallLog
import android.telephony.SubscriptionManager
import androidx.core.content.ContextCompat
import android.Manifest
import ir.cognitivekernel.androidlog.data.CallDatabase
import ir.cognitivekernel.androidlog.data.MissedCall

class CallLogScanner(private val context: Context) {
    suspend fun collect() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            SyncDiagnostics.log(context, "مجوز گزارش تماس یا وضعیت سیم‌کارت‌ها داده نشده است؛ جمع‌آوری انجام نشد.")
            return
        }

        val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        val simNumbers = mapOf(
            0 to prefs.getString("sim1_number", prefs.getString("owner_number", null))?.trim().orEmpty(),
            1 to prefs.getString("sim2_number", null)?.trim().orEmpty()
        )
        if (simNumbers.values.none { it.isNotBlank() }) return

        val subscriptions = try {
            val manager = context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as SubscriptionManager
            manager.activeSubscriptionInfoList.orEmpty().associate { it.subscriptionId.toString() to it.simSlotIndex }
        } catch (e: SecurityException) {
            SyncDiagnostics.log(context, "خواندن شناسه سیم‌کارت‌ها مجاز نیست؛ تماس‌ها برای جلوگیری از انتساب اشتباه ذخیره نشدند.")
            return
        }

        val dao = CallDatabase.get(context).missedCallDao()
        val lastScan = prefs.getLong("last_scan_ms", 0L)
        if (lastScan == 0L) {
            prefs.edit().putLong("last_scan_ms", System.currentTimeMillis()).apply()
            SyncDiagnostics.log(context, "زمان شروع جمع‌آوری ثبت شد؛ تماس‌های بعد از این زمان بررسی می‌شوند.")
            return
        }

        val projection = arrayOf(
            CallLog.Calls._ID, CallLog.Calls.NUMBER, CallLog.Calls.CACHED_NAME,
            CallLog.Calls.DATE, CallLog.Calls.TYPE, CallLog.Calls.DURATION,
            CallLog.Calls.PHONE_ACCOUNT_ID, CallLog.Calls.PHONE_ACCOUNT_COMPONENT_NAME
        )
        val supportedTypes = listOf(
            CallLog.Calls.INCOMING_TYPE, CallLog.Calls.OUTGOING_TYPE,
            CallLog.Calls.MISSED_TYPE, CallLog.Calls.REJECTED_TYPE,
            CallLog.Calls.BLOCKED_TYPE, CallLog.Calls.ANSWERED_EXTERNALLY_TYPE
        )
        val placeholders = supportedTypes.joinToString(",") { "?" }
        val selection = "${CallLog.Calls.TYPE} IN ($placeholders) AND ${CallLog.Calls.DATE} >= ?"
        val args = (supportedTypes.map { it.toString() } + lastScan.toString()).toTypedArray()
        var newest = lastScan
        var unmapped = 0

        context.contentResolver.query(
            CallLog.Calls.CONTENT_URI, projection, selection, args, "${CallLog.Calls.DATE} ASC"
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(CallLog.Calls._ID)
            val numberCol = cursor.getColumnIndexOrThrow(CallLog.Calls.NUMBER)
            val nameCol = cursor.getColumnIndexOrThrow(CallLog.Calls.CACHED_NAME)
            val dateCol = cursor.getColumnIndexOrThrow(CallLog.Calls.DATE)
            val typeCol = cursor.getColumnIndexOrThrow(CallLog.Calls.TYPE)
            val durationCol = cursor.getColumnIndexOrThrow(CallLog.Calls.DURATION)
            val accountIdCol = cursor.getColumnIndex(CallLog.Calls.PHONE_ACCOUNT_ID)
            val componentCol = cursor.getColumnIndex(CallLog.Calls.PHONE_ACCOUNT_COMPONENT_NAME)

            while (cursor.moveToNext()) {
                val date = cursor.getLong(dateCol)
                val accountId = if (accountIdCol >= 0 && !cursor.isNull(accountIdCol)) cursor.getString(accountIdCol) else null
                val component = if (componentCol >= 0 && !cursor.isNull(componentCol)) cursor.getString(componentCol) else null
                val slot = accountId?.let { subscriptions[it] }
                val isTelephonyAccount = component == null || component.contains("TelephonyConnectionService", ignoreCase = true)
                if (slot == null || slot !in 0..1 || !isTelephonyAccount) {
                    unmapped++
                    if (date > newest) newest = date
                    continue
                }

                val owner = simNumbers[slot].orEmpty()
                if (owner.isBlank()) {
                    if (date > newest) newest = date
                    continue
                }

                val type = cursor.getInt(typeCol)
                val duration = cursor.getLong(durationCol)
                val direction = if (type == CallLog.Calls.OUTGOING_TYPE) "OUTGOING" else "INCOMING"
                val status = when {
                    type == CallLog.Calls.MISSED_TYPE || type == CallLog.Calls.REJECTED_TYPE ||
                        type == CallLog.Calls.BLOCKED_TYPE -> "MISSED"
                    type == CallLog.Calls.ANSWERED_EXTERNALLY_TYPE -> "ANSWERED"
                    duration > 0L -> "ANSWERED"
                    else -> "MISSED"
                }
                dao.insert(MissedCall(
                    callLogId = cursor.getLong(idCol),
                    ownerNumber = owner,
                    callerNumber = cursor.getString(numberCol).orEmpty(),
                    callerName = if (cursor.isNull(nameCol)) null else cursor.getString(nameCol),
                    callTimeEpochMs = date,
                    direction = direction,
                    status = status
                ))
                if (date > newest) newest = date
            }
        }
        if (newest > lastScan) prefs.edit().putLong("last_scan_ms", newest).apply()
        if (unmapped > 0) SyncDiagnostics.log(context, "$unmapped تماس به سیم‌کارت فعال قابل انتساب نبود و برای جلوگیری از ثبت روی خط اشتباه نادیده گرفته شد.")
    }
}
