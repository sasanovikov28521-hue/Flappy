package dev.flapbot

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.content.ClipData
import android.content.ClipboardManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class MainActivity : Activity() {
    private lateinit var status: TextView


    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)

        val pad = (16 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(pad, pad * 2, pad, pad)
        }
        fun label(t: String) = TextView(this).apply { text = t; textSize = 15f; setPadding(0, pad / 2, 0, pad / 2) }
        fun button(t: String, f: () -> Unit) = Button(this).apply { text = t; setOnClickListener { f() } }

        root.addView(TextView(this).apply { text = "FlapBot  сборка 14 (интервал настраивается)"; textSize = 22f; gravity = Gravity.START })
        root.addView(label("Бот смотрит на экран и сам нажимает, чтобы птица пролетала между трубами."))
        BotSettings.load(this)
        val intervalLabel = label("")
        fun refresh() { intervalLabel.text = "Интервал между нажатиями: " + "%.2f".format(BotSettings.intervalMs / 1000.0) + " с" }
        val intervalRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        intervalRow.addView(button("−0.05") {
            BotSettings.intervalMs = (BotSettings.intervalMs - 50).coerceAtLeast(150); BotSettings.save(this); refresh()
        })
        intervalRow.addView(button("+0.05") {
            BotSettings.intervalMs = (BotSettings.intervalMs + 50).coerceAtMost(2000); BotSettings.save(this); refresh()
        })
        refresh()
        root.addView(intervalLabel)
        root.addView(intervalRow)
        root.addView(button("1. Включить службу нажатий") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        root.addView(label("В списке найдите FlapBot и включите его."))
        root.addView(button("2. Запустить бота") { askCapture() })
        root.addView(label("Разрешите запись экрана. У вас 3 секунды, чтобы открыть игру."))
        root.addView(button("Стоп") {
            stopService(Intent(this, BotService::class.java))
            status.text = "Остановлен"
        })
        root.addView(button("Показать журнал") {
            val d = BotLog.dump(20)
            status.text = if (d.isEmpty()) "Журнал пуст" else d
        })
        root.addView(button("Копировать журнал") {
            val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("FlapBot", BotLog.dump()))
            status.text = "Скопировано. Вставьте в чат."
        })
        status = label("")
        status.typeface = android.graphics.Typeface.MONOSPACE
        status.textSize = 11f
        root.addView(status)
        setContentView(ScrollView(this).apply { addView(root) })
    }

    private fun askCapture() {
        if (TapService.instance == null) {
            status.text = "Сначала включите службу нажатий (шаг 1)."
            return
        }
        val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        @Suppress("DEPRECATION")
        startActivityForResult(mpm.createScreenCaptureIntent(), 100)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 100 && resultCode == RESULT_OK && data != null) {
            startForegroundService(Intent(this, BotService::class.java).putExtra("code", resultCode).putExtra("data", data))
            status.text = "Бот запущен. Откройте игру."
        } else status.text = "Запись экрана не разрешена."
    }
}
