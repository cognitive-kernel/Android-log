package ir.cognitivekernel.androidlog

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import ir.cognitivekernel.androidlog.data.CallDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            CallLogScanner(applicationContext).collect()
            val cm = applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val network = cm.activeNetwork ?: return@withContext Result.retry()
            val caps = cm.getNetworkCapabilities(network) ?: return@withContext Result.retry()
            if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return@withContext Result.retry()

            val prefs = applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)
            val endpoint = prefs.getString("api_url", "").orEmpty().trim()
            val token = prefs.getString("api_token", "").orEmpty().trim()
            if (!endpoint.startsWith("https://") || token.isBlank()) return@withContext Result.failure()

            val dao = CallDatabase.get(applicationContext).missedCallDao()
            val pending = dao.pending()
            if (pending.isEmpty()) return@withContext Result.success()

            val records = JSONArray()
            pending.forEach { call ->
                records.put(JSONObject().apply {
                    put("event_id", call.callLogId.toString())
                    put("owner_number", call.ownerNumber)
                    put("caller_number", call.callerNumber)
                    put("caller_name", call.callerName ?: JSONObject.NULL)
                    put("call_time_epoch_ms", call.callTimeEpochMs)
                })
            }
            val connection = (URL(endpoint.trimEnd('/') + "/api/missed-calls.php").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15000
                readTimeout = 20000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Authorization", "Bearer $token")
            }
            connection.outputStream.use { it.write(JSONObject().put("calls", records).toString().toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            if (code !in 200..299) return@withContext if (code >= 500) Result.retry() else Result.failure()
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            val accepted = JSONObject(body).optBoolean("success", false)
            if (!accepted) return@withContext Result.retry()
            dao.markSynced(pending.map { it.id })
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}
