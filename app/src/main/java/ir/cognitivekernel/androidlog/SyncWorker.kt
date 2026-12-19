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
import java.net.InetAddress
import java.net.URL

class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            val prefs = applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)
            val endpoint = prefs.getString("api_url", "").orEmpty().trim()
            val token = prefs.getString("api_token", "").orEmpty().trim()
            if (endpoint.isBlank() || token.isBlank()) return@withContext Result.failure()

            val baseUrl = URL(endpoint)
            if (baseUrl.protocol !in setOf("http", "https")) return@withContext Result.failure()

            // Only private/local server addresses are accepted; no public Internet endpoint is contacted.
            val resolvedAddresses = InetAddress.getAllByName(baseUrl.host)
            if (resolvedAddresses.isEmpty() || resolvedAddresses.any { !it.isSiteLocalAddress }) {
                return@withContext Result.failure()
            }

            val connectivity = applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val wifiNetwork = connectivity.allNetworks.firstOrNull { network ->
                connectivity.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
            } ?: return@withContext Result.retry()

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

            val apiUrl = URL(endpoint.trimEnd('/') + "/api/missed-calls.php")
            val connection = (wifiNetwork.openConnection(apiUrl) as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 10000
                readTimeout = 15000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Authorization", "Bearer $token")
            }
            val payload = JSONObject().put("calls", records).toString().toByteArray(Charsets.UTF_8)
            connection.outputStream.use { it.write(payload) }
            val code = connection.responseCode
            val response = (if (code in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            connection.disconnect()

            if (code !in 200..299) return@withContext if (code >= 500) Result.retry() else Result.failure()
            if (!JSONObject(response).optBoolean("success", false)) return@withContext Result.retry()

            dao.markSynced(pending.map { it.id })
            Result.success()
        } catch (_: Exception) {
            // Wi-Fi may be connected while the internal server is unavailable. Keep data and retry.
            Result.retry()
        }
    }
}