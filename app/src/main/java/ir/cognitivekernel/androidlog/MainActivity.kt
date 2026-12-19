package ir.cognitivekernel.androidlog

import android.Manifest
import android.database.ContentObserver
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.CallLog
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.work.*
import ir.cognitivekernel.androidlog.data.CallDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    private lateinit var owner: EditText
    private lateinit var apiUrl: EditText
    private lateinit var token: EditText
    private lateinit var status: TextView
    private lateinit var diagnostics: TextView
    private var observerRegistered = false

    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        status.text = if (granted) "دسترسی به گزارش تماس فعال شد." else "برای ثبت تماس‌ها، مجوز گزارش تماس لازم است."
        if (granted) startCollection()
    }

    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) { enqueueCollection() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("settings", Context.MODE_PRIVATE)
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(28, 32, 28, 24) }
        layout.addView(TextView(this).apply { text = "ثبت تماس‌های ورودی و خروجی"; textSize = 22f })
        layout.addView(TextView(this).apply { text = "شماره صاحب خط" })
        owner = field(prefs.getString("owner_number", "").orEmpty(), "مثلاً 0912...")
        layout.addView(owner)
        layout.addView(TextView(this).apply { text = "آدرس پایه سرور داخلی" })
        apiUrl = field(prefs.getString("api_url", "").orEmpty(), "http://192.168.1.76:8080/Android-Log/server")
        layout.addView(apiUrl)
        layout.addView(TextView(this).apply { text = "کلید دسترسی API" })
        token = field(prefs.getString("api_token", "").orEmpty(), "API token")
        token.inputType = textInputTypePassword()
        layout.addView(token)
        val save = Button(this).apply { text = "ذخیره تنظیمات و فعال‌سازی" }
        layout.addView(save)
        status = TextView(this).apply { text = "اطلاعات تماس ابتدا در حافظه داخلی گوشی ذخیره می‌شود."; setPadding(0, 20, 0, 8) }
        layout.addView(status)

        layout.addView(TextView(this).apply {
            text = "وضعیت ذخیره‌سازی و همگام‌سازی"
            textSize = 18f
            setPadding(0, 24, 0, 8)
        })
        diagnostics = TextView(this).apply { text = "در حال خواندن وضعیت..."; textSize = 14f }
        layout.addView(diagnostics)
        val refresh = Button(this).apply { text = "به‌روزرسانی وضعیت" }
        layout.addView(refresh)
        refresh.setOnClickListener { refreshDiagnostics() }

        setContentView(ScrollView(this).apply { addView(layout) })
        refreshDiagnostics()

        save.setOnClickListener {
            val number = owner.text.toString().trim()
            val endpoint = apiUrl.text.toString().trim()
            if (number.isBlank()) { owner.error = "شماره صاحب خط الزامی است"; return@setOnClickListener }
            if (!(endpoint.startsWith("http://") || endpoint.startsWith("https://")) || token.text.isBlank()) {
                apiUrl.error = "آدرس سرور داخلی و کلید API را وارد کنید"
                return@setOnClickListener
            }
            prefs.edit().putString("owner_number", number)
                .putString("api_url", endpoint)
                .putString("api_token", token.text.toString().trim()).apply()
            status.text = "تنظیمات ذخیره شد؛ ثبت محلی مستقل از شبکه فعال است."
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED) startCollection()
            else permission.launch(Manifest.permission.READ_CALL_LOG)
        }
    }

    private fun field(value: String, hintText: String) = EditText(this).apply {
        setText(value); hint = hintText; setSingleLine(true)
    }

    private fun textInputTypePassword(): Int =
        android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD

    private fun refreshDiagnostics() {
        diagnostics.text = "در حال خواندن وضعیت..."
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                val dao = CallDatabase.get(applicationContext).missedCallDao()
                val total = dao.count()
                val pending = dao.pendingCount()
                val synced = dao.syncedCount()
                val prefs = getSharedPreferences("settings", Context.MODE_PRIVATE)
                val attempt = prefs.getLong("last_sync_attempt_ms", 0L)
                val syncState = prefs.getString("last_sync_status", "هنوز تلاش همگام‌سازی ثبت نشده است").orEmpty()
                val syncError = prefs.getString("last_sync_error", "").orEmpty()
                val time = if (attempt > 0L) SimpleDateFormat("yyyy/MM/dd HH:mm:ss", Locale.getDefault()).format(Date(attempt)) else "ثبت نشده"
                "کل تماس‌های ذخیره‌شده: $total\nدر انتظار ارسال: $pending\nارسال‌شده به سرور: $synced\nآخرین تلاش ارسال: $time\nوضعیت آخرین ارسال: $syncState" +
                    if (syncError.isNotBlank()) "\nجزئیات خطا: $syncError" else ""
            }
            diagnostics.text = result
        }
    }

    private fun startCollection() {
        registerCallLogObserver()
        enqueueCollection()
        val request = PeriodicWorkRequestBuilder<CollectionWorker>(15, java.util.concurrent.TimeUnit.MINUTES).build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "missed-call-collection", ExistingPeriodicWorkPolicy.KEEP, request
        )
        status.text = "ثبت محلی فعال است؛ ارسال فقط پس از پیدا شدن سرور روی Wi-Fi انجام می‌شود."
        refreshDiagnostics()
    }

    private fun registerCallLogObserver() {
        if (!observerRegistered) {
            contentResolver.registerContentObserver(CallLog.Calls.CONTENT_URI, true, observer)
            observerRegistered = true
        }
    }

    private fun enqueueCollection() {
        val request = OneTimeWorkRequestBuilder<CollectionWorker>().build()
        WorkManager.getInstance(this).enqueueUniqueWork(
            "missed-call-collect-now", ExistingWorkPolicy.KEEP, request
        )
    }

    override fun onResume() {
        super.onResume()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED) {
            registerCallLogObserver()
            enqueueCollection()
        }
        refreshDiagnostics()
    }

    override fun onPause() {
        if (observerRegistered) {
            contentResolver.unregisterContentObserver(observer)
            observerRegistered = false
        }
        super.onPause()
    }
}
