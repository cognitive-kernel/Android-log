package ir.cognitivekernel.androidlog

import android.Manifest
import android.database.ContentObserver
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.CallLog
import android.view.Gravity
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.work.*

class MainActivity : ComponentActivity() {
    private lateinit var owner: EditText
    private lateinit var apiUrl: EditText
    private lateinit var token: EditText
    private lateinit var status: TextView
    private var observerRegistered = false
    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        status.text = if (granted) "دسترسی به گزارش تماس فعال شد." else "برای ثبت تماس ازدست‌رفته، مجوز گزارش تماس لازم است."
        if (granted) startCollection()
    }
    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) { enqueueSync() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("settings", Context.MODE_PRIVATE)
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(28, 32, 28, 24) }
        layout.addView(TextView(this).apply { text = "ثبت تماس‌های ازدست‌رفته"; textSize = 22f })
        layout.addView(TextView(this).apply { text = "شماره صاحب خط (در اولین اجرا ثبت شود)" })
        owner = field(prefs.getString("owner_number", "").orEmpty(), "مثلاً 0912...")
        layout.addView(owner)
        layout.addView(TextView(this).apply { text = "آدرس پایه سرویس PHP (HTTPS)" })
        apiUrl = field(prefs.getString("api_url", "").orEmpty(), "https://example.com/call-log")
        layout.addView(apiUrl)
        layout.addView(TextView(this).apply { text = "کلید دسترسی API" })
        token = field(prefs.getString("api_token", "").orEmpty(), "API token")
        token.inputType =  textInputTypePassword()
        layout.addView(token)
        val save = Button(this).apply { text = "ذخیره تنظیمات و فعال‌سازی" }
        layout.addView(save)
        status = TextView(this).apply { text = "اطلاعات تماس فقط با مجوز شما خوانده می‌شود."; setPadding(0, 24, 0, 0) }
        layout.addView(status)
        setContentView(ScrollView(this).apply { addView(layout) })
        save.setOnClickListener {
            val number = owner.text.toString().trim()
            if (number.isBlank()) { owner.error = "شماره صاحب خط الزامی است"; return@setOnClickListener }
            prefs.edit().putString("owner_number", number)
                .putString("api_url", apiUrl.text.toString().trim())
                .putString("api_token", token.text.toString().trim()).apply()
            if (!apiUrl.text.toString().trim().startsWith("https://") || token.text.isBlank()) {
                status.text = "شماره ذخیره شد؛ برای همگام‌سازی، آدرس HTTPS و کلید API را تکمیل کنید."
            } else status.text = "تنظیمات ذخیره شد."
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED) startCollection()
            else permission.launch(Manifest.permission.READ_CALL_LOG)
        }
    }

    private fun field(value: String, hintText: String) = EditText(this).apply {
        setText(value); hint = hintText; setSingleLine(true)
    }

    private fun textInputTypePassword(): Int = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD

    private fun startCollection() {
        registerCallLogObserver()
        enqueueSync()
        val request = PeriodicWorkRequestBuilder<SyncWorker>(15, java.util.concurrent.TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork("missed-call-sync", ExistingPeriodicWorkPolicy.KEEP, request)
        status.text = "ثبت محلی فعال است؛ همگام‌سازی هنگام اتصال Wi-Fi انجام می‌شود."
    }

    private fun registerCallLogObserver() {
        if (!observerRegistered) {
            contentResolver.registerContentObserver(CallLog.Calls.CONTENT_URI, true, observer)
            observerRegistered = true
        }
    }

    private fun enqueueSync() {
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(this).enqueueUniqueWork("missed-call-sync-now", ExistingWorkPolicy.REPLACE, request)
    }

    override fun onResume() {
        super.onResume()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED) {
            registerCallLogObserver()
            enqueueSync()
        }
    }

    override fun onPause() {
        if (observerRegistered) {
            contentResolver.unregisterContentObserver(observer)
            observerRegistered = false
        }
        super.onPause()
    }
}
