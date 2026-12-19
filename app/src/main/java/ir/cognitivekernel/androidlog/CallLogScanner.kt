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
            prefs.edit().putLong("last_scan_ms", System.currentTimeMillis()).apply()
            return
        }

        val projection = arrayOf(
            CallLog.Calls._ID,
            CallLog.Calls.NUMBER,
            CallLog.Calls.CACHED_NAME,
            CallLog.Calls.DATE,
            CallLog.Calls.TYPE,
            CallLog.Calls.DURATION
        )
        val supportedTypes = listOf(
            CallLog.Calls.INCOMING_TYPE,
            CallLog.Calls.OUTGOING_TYPE,
            CallLog.Calls.MISSED_TYPE,
            CallLog.Calls.REJECTED_TYPE,
            CallLog.Calls.BLOCKED_TYPE,
            CallLog.Calls.ANSWERED_EXTERNALLY_TYPE
        )
        val placeholders = supportedTypes.joinToString(",") { "?" }
        val selection = "${CallLog.Calls.TYPE} IN ($placeholders) AND ${CallLog.Calls.DATE} >= ?"
        val args = (supportedTypes.map { it.toString() } + lastScan.toString()).toTypedArray()

        context.contentResolver.query(
            CallLog.Calls.CONTENT_URI, projection, selection, args,
            "${CallLog.Calls.DATE} ASC"
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(CallLog.Calls._ID)
            val numberCol = cursor.getColumnIndexOrThrow(CallLog.Calls.NUMBER)
            val nameCol = cursor.getColumnIndexOrThrow(CallLog.Calls.CACHED_NAME)
            val dateCol = cursor.getColumnIndexOrThrow(CallLog.Calls.DATE)
            val typeCol = cursor.getColumnIndexOrThrow(CallLog.Calls.TYPE)
            val durationCol = cursor.getColumnIndexOrThrow(CallLog.Calls.DURATION)
            var newest = lastScan

            while (cursor.moveToNext()) {
                val date = cursor.getLong(dateCol)
                val type = cursor.getInt(typeCol)
                val duration = cursor.getLong(durationCol)
                val direction = if (type == CallLog.Calls.OUTGOING_TYPE) "OUTGOING" else "INCOMING"
                val status = when {
                    type == CallLog.Calls.MISSED_TYPE ||
                        type == CallLog.Calls.REJECTED_TYPE ||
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
            if (newest > lastScan) prefs.edit().putLong("last_scan_ms", newest).apply()
        }
    }
}
