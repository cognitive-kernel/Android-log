package ir.cognitivekernel.androidlog

import android.content.Context
import android.provider.CallLog
import ir.cognitivekernel.androidlog.data.CallDatabase
import ir.cognitivekernel.androidlog.data.MissedCall

class CallLogScanner(private val context: Context) {
    suspend fun collect() {
        val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        val owner = prefs.getString("owner_number", null)?.trim().orEmpty()
        if (owner.isBlank()) return
        val dao = CallDatabase.get(context).missedCallDao()
        var lastScan = prefs.getLong("last_scan_ms", 0L)
        if (lastScan == 0L) {
            lastScan = System.currentTimeMillis()
            prefs.edit().putLong("last_scan_ms", lastScan).apply()
            return
        }
        val projection = arrayOf(CallLog.Calls._ID, CallLog.Calls.NUMBER, CallLog.Calls.CACHED_NAME, CallLog.Calls.DATE)
        context.contentResolver.query(
            CallLog.Calls.CONTENT_URI, projection,
            "${CallLog.Calls.TYPE} = ? AND ${CallLog.Calls.DATE} > ?",
            arrayOf(CallLog.Calls.MISSED_TYPE.toString(), lastScan.toString()),
            "${CallLog.Calls.DATE} ASC"
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(CallLog.Calls._ID)
            val numberCol = cursor.getColumnIndexOrThrow(CallLog.Calls.NUMBER)
            val nameCol = cursor.getColumnIndexOrThrow(CallLog.Calls.CACHED_NAME)
            val dateCol = cursor.getColumnIndexOrThrow(CallLog.Calls.DATE)
            var newest = lastScan
            while (cursor.moveToNext()) {
                val date = cursor.getLong(dateCol)
                dao.insert(MissedCall(
                    callLogId = cursor.getLong(idCol),
                    ownerNumber = owner,
                    callerNumber = cursor.getString(numberCol).orEmpty(),
                    callerName = if (cursor.isNull(nameCol)) null else cursor.getString(nameCol),
                    callTimeEpochMs = date
                ))
                if (date > newest) newest = date
            }
            if (newest > lastScan) prefs.edit().putLong("last_scan_ms", newest).apply()
        }
    }
}
