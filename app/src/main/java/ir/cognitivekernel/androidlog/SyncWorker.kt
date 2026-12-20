package ir.cognitivekernel.androidlog

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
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
        var connection: HttpURLConnection? = null
        try {
            val prefs = applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)
            val endpoint = prefs.getString("api_url", "").orEmpty().trim()
            val token = prefs.getString("api_token", "").orEmpty().trim()
            if (endpoint.isBlank() || token.isBlank()) {
                SyncDiagnostics.log(applicationContext, "تنظیمات سرور یا کلید API وارد نشده است.")
                return@withContext Result.failure()
            }

            val baseUrl = try {
                URL(endpoint)
            } catch (e: Exception) {
                SyncDiagnostics.log(applicationContext, "آدرس سرور نامعتبر است: ${e.message ?: e.javaClass.simpleName}")
                return@withContext Result.failure()
            }
            if (baseUrl.protocol !in setOf("http", "https")) {
                SyncDiagnostics.log(applicationContext, "پروتکل آدرس سرور مجاز نیست؛ فقط HTTP یا HTTPS پشتیبانی می‌شود.")
                return@withContext Result.failure()
            }

            val connectivity = applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val wifiNetworks = connectivity.allNetworks.filter { network ->
                connectivity.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
            }
            if (wifiNetworks.isEmpty()) {
                SyncDiagnostics.log(applicationContext, "شبکه Wi-Fi در دسترس نیست؛ اطلاعات روی گوشی باقی ماند و ارسال مجدداً تلاش می‌شود.")
                return@withContext Result.retry()
            }

            // Select only a Wi-Fi network whose own routing table can reach every
            // private address returned for the configured server host.
            var wifiNetwork: Network? = null
            var hasOnlyPrivateServerAddresses = false
            for (candidate in wifiNetworks) {
                val addresses = try {
                    candidate.getAllByName(baseUrl.host)
                } catch (_: Exception) {
                    continue
                }
                if (addresses.isEmpty()) continue
                if (addresses.any { !it.isSiteLocalAddress }) {
                    continue
                }
                hasOnlyPrivateServerAddresses = true

                val routes = connectivity.getLinkProperties(candidate)?.routes.orEmpty()
                if (addresses.all { address -> routes.any { route -> route.matches(address) } }) {
                    wifiNetwork = candidate
                    break
                }
            }

            if (wifiNetwork == null) {
                val message = if (hasOnlyPrivateServerAddresses) {
                    "شبکه Wi-Fi پیدا نشد که مسیر دسترسی به IP خصوصی سرور را داشته باشد؛ اطلاعات محلی حفظ شد و ارسال مجدداً تلاش می‌شود."
                } else {
                    "سرور از طریق Wi-Fi به IP خصوصی resolve نشد؛ برای جلوگیری از ارسال به اینترنت عمومی، ارسال انجام نشد."
                }
                SyncDiagnostics.log(applicationContext, message)
                return@withContext if (hasOnlyPrivateServerAddresses) Result.retry() else Result.failure()
            }

            val dao = CallDatabase.get(applicationContext).missedCallDao()
            val pending = dao.pending()
            if (pending.isEmpty()) {
                SyncDiagnostics.log(applicationContext, "همگام‌سازی اجرا شد؛ تماس در انتظار ارسال وجود ندارد.")
                return@withContext Result.success()
            }

            val records = JSONArray()
            pending.forEach { call ->
                records.put(JSONObject().apply {
                    put("event_id", call.callLogId.toString())
                    put("owner_number", call.ownerNumber)
                    put("caller_number", call.callerNumber)
                    put("caller_name", call.callerName ?: JSONObject.NULL)
                    put("call_time_epoch_ms", call.callTimeEpochMs)
                    put("direction", call.direction)
                    put("status", call.status)
                })
            }

            val apiUrl = URL(endpoint.trimEnd('/') + "/api/missed-calls.php")
            connection = (wifiNetwork.openConnection(apiUrl) as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 20000
                readTimeout = 20000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Authorization", "Bearer $token")
            }
            val payload = JSONObject().put("calls", records).toString().toByteArray(Charsets.UTF_8)
            connection.outputStream.use { it.write(payload) }
            val code = connection.responseCode
            val response = (if (code in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()

            if (code !in 200..299) {
                val reason = when (code) {
                    401 -> "احراز هویت API ناموفق است؛ کلید ارسال‌شده پذیرفته نشد (HTTP 401)."
                    403 -> "سرور دسترسی به API را ممنوع کرده است (HTTP 403)."
                    404 -> "مسیر API روی سرور پیدا نشد."
                    400, 405, 422 -> "درخواست ارسالی توسط API پذیرفته نشد."
                    else -> "سرور پاسخ HTTP $code برگرداند."
                }
                SyncDiagnostics.log(applicationContext, "$reason تعداد تماس‌های ارسال‌نشده: ${pending.size}.")
                return@withContext if (code >= 500 || code == 408 || code == 429) Result.retry() else Result.failure()
            }

            val success = try {
                JSONObject(response).optBoolean("success", false)
            } catch (e: Exception) {
                SyncDiagnostics.log(applicationContext, "پاسخ سرور JSON معتبر نیست؛ کد HTTP: $code.")
                return@withContext Result.retry()
            }
            if (!success) {
                SyncDiagnostics.log(applicationContext, "سرور درخواست را دریافت کرد اما success=true برنگرداند؛ تعداد در انتظار: ${pending.size}.")
                return@withContext Result.retry()
            }

            dao.markSynced(pending.map { it.id })
            SyncDiagnostics.log(applicationContext, "همگام‌سازی موفق بود؛ ${pending.size} تماس به سرور ارسال و در گوشی همگام‌شده علامت‌گذاری شد.")
            Result.success()
        } catch (e: Exception) {
            SyncDiagnostics.log(
                applicationContext,
                "خطای همگام‌سازی: ${e.javaClass.simpleName}: ${e.message ?: "بدون جزئیات"}؛ اطلاعات محلی حذف نشد."
            )
            Result.retry()
        } finally {
            connection?.disconnect()
        }
    }
}