package ir.cognitivekernel.androidlog

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object SyncDiagnostics {
    private const val PREFS = "sync_diagnostics"
    private const val KEY_ENTRIES = "entries"
    private const val MAX_ENTRIES = 100

    @Synchronized
    fun log(context: Context, message: String) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
        val previous = prefs.getString(KEY_ENTRIES, "").orEmpty()
            .lineSequence().filter { it.isNotBlank() }.toList()
        val updated = (listOf("$timestamp | $message") + previous).take(MAX_ENTRIES)
        prefs.edit().putString(KEY_ENTRIES, updated.joinToString("\n")).apply()
    }

    fun read(context: Context): String =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_ENTRIES, "").orEmpty()
            .ifBlank { "هنوز رویدادی ثبت نشده است." }
}
