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
import androidx.work.*
import ir.cognitivekernel.androidlog.data.CallDatabase
import kotlinx.coroutines.runBlocking

class MainActivity : ComponentActivity() {
    private lateinit var owner: EditText
    private lateinit var apiUrl: EditText
    private lateinit var token: EditText
    private lateinit var status: TextView
    private lateinit var counts: TextView
    private lateinit var diagnostics: TextView
    private var observerRegistered = false

    private val permission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        val granted = grants[Manifest.permission.READ_CALL_LOG] == true &&
            grants[Manifest.permission.READ_PHONE_STATE] == true
        status.text = if (granted) "دسترسی ثبت تماس و تشخیص پایان تماس فعال شد."
            else "برای ثبت خودکار تماس‌ها، مجوز گزارش تماس و وضعیت تلفن لازم است."
        if (granted) startCollection()
        refreshDiagnostics()
    }

    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) { enqueueCollection() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("settings", Context.MODE_PRIVATE)
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(28, 32, 28, 24) }
        layout.addView(TextView(this).apply { text = "گزارش تماس‌ها"; textSize = 22f })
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

        status = TextView(this).apply {
            text = "اطلاعات تماس در حافظه خصوصی برنامه ذخیره می‌شود."
            setPadding(0, 20, 0, 12)
        }
        layout.addView(status)
        layout.addView(TextView(this).apply { text = "وضعیت اطلاعات محلی"; textSize = 18f })
        counts = TextView(this).apply { setPadding(0, 8, 0, 8) }
        layout.addView(counts)
        val refresh = Button(this).apply { text = "به‌روزرسانی وضعیت و لاگ" }
        layout.addView(refresh)
        diagnostics = TextView(this).apply {
            textSize = 12f
            setTextIsSelectable(true)
            setPadding(0, 8, 0, 8)
        }
        layout.addView(diagnostics)
        setContentView(ScrollView(this).apply { addView(layout) })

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
            SyncDiagnostics.log(this, "تنظیمات سرور ذخیره شد؛ جمع‌آوری و همگام‌سازی فعال شد.")
            status.text = "تنظیمات ذخیره شد؛ ثبت محلی مستقل از شبکه فعال است."
            if (hasMonitoringPermissions()) startCollection()
            else permission.launch(arrayOf(Manifest.permission.READ_CALL_LOG, Manifest.permission.READ_PHONE_STATE))
        }
        refresh.setOnClickListener { refreshDiagnostics() }
        refreshDiagnostics()
    }

    private fun field(value: String, hintText: String) = EditText(this).apply {
        setText(value); hint = hintText; setSingleLine(true)
    }

    private fun textInputTypePassword(): Int =
        android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD

    private fun refreshDiagnostics() {
        diagnostics.text = SyncDiagnostics.read(this)
        Thread {
            try {
                val dao = CallDatabase.get(applicationContext).missedCallDao()
                val (total, pending, synced) = runBlocking {
                    Triple(dao.count(), dao.countPending(), dao.countSynced())
                }
                runOnUiThread {
                    counts.text = "کل تماس‌های ذخیره‌شده: $total\nدر انتظار ارسال: $pending\nهمگام‌شده با سرور: $synced"
                    diagnostics.text = SyncDiagnostics.read(this)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    counts.text = "خواندن دیتابیس محلی ناموفق بود: ${e.message ?: e.javaClass.simpleName}"
                }
            }
        }.start()
    }

    private fun hasMonitoringPermissions(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED

    private fun startCollection() {
        registerCallLogObserver()
        enqueueCollection()
        val request = PeriodicWorkRequestBuilder<CollectionWorker>(15, java.util.concurrent.TimeUnit.MINUTES).build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "missed-call-collection", ExistingPeriodicWorkPolicy.KEEP, request
        )
        status.text = "ثبت محلی فعال است؛ ارسال فقط از طریق Wi-Fi به سرور داخلی انجام می‌شود."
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
        if (hasMonitoringPermissions()) {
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
