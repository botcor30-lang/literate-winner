package com.botcore.vox

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.AlarmClock
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.widget.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity(), TextToSpeech.OnInitListener {
    private var speech: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private lateinit var status: TextView
    private lateinit var transcript: TextView
    private lateinit var history: TextView
    private lateinit var listenButton: Button
    private val prefs by lazy { getSharedPreferences("vox_local", Context.MODE_PRIVATE) }
    private val bg = Color.rgb(13, 15, 17)
    private val panel = Color.rgb(25, 29, 32)
    private val cyan = Color.rgb(88, 220, 235)
    private val white = Color.rgb(239, 243, 245)
    private val muted = Color.rgb(155, 165, 171)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = bg
        window.navigationBarColor = bg
        tts = TextToSpeech(this, this)
        buildUi()
        refreshHistory()
        requestAudioPermission()
    }

    private fun buildUi() {
        val scroll = ScrollView(this).apply { setBackgroundColor(bg) }
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(26), dp(22), dp(24))
        }
        scroll.addView(page)
        page.addView(TextView(this).apply {
            text = "VOX"; textSize = 34f; letterSpacing = .18f
            setTextColor(white); typeface = Typeface.create("sans-serif", Typeface.BOLD)
        })
        page.addView(label("LOCAL-FIRST VOICE CONTROL", 11f, cyan).apply {
            setPadding(0, dp(3), 0, dp(24))
        })
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            setPadding(dp(18), dp(26), dp(18), dp(26)); background = rounded(panel, 24)
        }
        page.addView(hero, lp(-1, -2, bottom = 18))
        status = label("Готов к работе", 15f, muted).apply { gravity = Gravity.CENTER }
        hero.addView(status)
        listenButton = Button(this).apply {
            text = "НАЧАТЬ ГОВОРИТЬ"; textSize = 14f; setTextColor(Color.BLACK)
            isAllCaps = false; setBackgroundColor(cyan); setOnClickListener { startListening() }
        }
        hero.addView(listenButton, lp(-1, 54, top = 20, bottom = 14))
        transcript = label("Нажми кнопку и произнеси команду", 15f, white).apply { gravity = Gravity.CENTER }
        hero.addView(transcript)

        page.addView(section("ЧТО УМЕЕТ VOX"))
        listOf(
            "«Открой Telegram»  ·  запуск приложений",
            "«Поставь будильник на 7:30»  ·  будильники",
            "«Открой настройки Wi-Fi»  ·  системные разделы",
            "«Включи режим без звука»  ·  настройки звука",
            "«Покажи мои команды»  ·  локальная история"
        ).forEach { page.addView(infoCard(it)) }

        page.addView(section("ПЛАВАЮЩАЯ КНОПКА"))
        page.addView(label("Показывается поверх других приложений после отдельного разрешения.", 13f, muted))
        page.addView(Button(this).apply {
            text = "ВКЛЮЧИТЬ ПЛАВАЮЩУЮ КНОПКУ"; isAllCaps = false
            setOnClickListener { enableFloating() }
        }, lp(-1, 50, top = 12))

        page.addView(section("ИСТОРИЯ НА ЭТОМ ТЕЛЕФОНЕ"))
        history = label("", 13f, muted).apply {
            setPadding(dp(14), dp(14), dp(14), dp(14)); background = rounded(panel, 16)
        }
        page.addView(history, lp(-1, -2, top = 8))
        page.addView(Button(this).apply {
            text = "ОЧИСТИТЬ ИСТОРИЮ"; isAllCaps = false
            setOnClickListener { prefs.edit().remove("history").apply(); refreshHistory() }
        }, lp(-1, 48, top = 10))
        page.addView(label(
            "Данные VOX сохраняются локально. Приложение не имеет разрешения INTERNET и не отправляет историю на собственный сервер.",
            11f, muted
        ).apply { setPadding(0, dp(24), 0, 0) })
        setContentView(scroll)
    }

    private fun startListening() {
        if (!hasAudioPermission()) { requestAudioPermission(); return }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            status.text = "Распознавание речи недоступно"; speak("Распознавание речи недоступно"); return
        }
        try {
            speech?.destroy()
            speech = if (Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(this))
                SpeechRecognizer.createOnDeviceSpeechRecognizer(this)
            else SpeechRecognizer.createSpeechRecognizer(this)

            speech?.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) { status.text = "Слушаю…"; listenButton.text = "СЛУШАЮ" }
                override fun onBeginningOfSpeech() { status.text = "Говори…" }
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() { status.text = "Обрабатываю…" }
                override fun onError(error: Int) { status.text = "Ошибка распознавания: $error"; listenButton.text = "НАЧАТЬ ГОВОРИТЬ" }
                override fun onResults(results: Bundle?) {
                    listenButton.text = "НАЧАТЬ ГОВОРИТЬ"
                    val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    if (spoken.isNullOrBlank()) status.text = "Команда не распознана"
                    else { transcript.text = "«$spoken»"; execute(spoken) }
                }
                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    if (!partial.isNullOrBlank()) transcript.text = partial
                }
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            }
            speech?.startListening(intent)
        } catch (_: Exception) {
            status.text = "Не удалось запустить микрофон"; listenButton.text = "НАЧАТЬ ГОВОРИТЬ"
        }
    }

    private fun execute(raw: String) {
        val c = raw.lowercase(Locale("ru"))
        addHistory(raw, "Получена")
        when {
            c.contains("telegram") -> launchByName(listOf("telegram"))
            c.contains("whatsapp") -> launchByName(listOf("whatsapp"))
            c.contains("youtube") -> launchByName(listOf("youtube"))
            c.contains("браузер") || c.contains("chrome") || c.contains("интернет") ->
                launchByName(listOf("chrome", "browser", "браузер"))
            c.contains("калькулятор") -> launchByName(listOf("calculator", "калькулятор"))
            c.contains("настройк") && (c.contains("wi-fi") || c.contains("wifi") || c.contains("вайф")) ->
                openSettings(Settings.ACTION_WIFI_SETTINGS, "Открываю настройки Wi-Fi")
            c.contains("настройк") -> openSettings(Settings.ACTION_SETTINGS, "Открываю настройки")
            c.contains("будильник") || c.contains("будиль") -> setAlarmFrom(c)
            c.contains("истори") || c.contains("мои команд") -> {
                status.text = "История хранится на этом телефоне"; speak("История хранится на этом телефоне")
            }
            c.contains("без звука") || c.contains("режим тишины") ->
                openSettings(Settings.ACTION_SOUND_SETTINGS, "Открой настройки звука")
            else -> {
                status.text = "Пока не умею выполнять эту команду"
                speak("Пока я не умею выполнять эту команду. Попробуй открыть Telegram или настройки")
                addHistory(raw, "Не поддерживается")
            }
        }
    }

    private fun launchByName(names: List<String>) {
        val pm = packageManager
        val match = pm.getInstalledApplications(PackageManager.GET_META_DATA).firstOrNull { app ->
            val label = pm.getApplicationLabel(app).toString().lowercase(Locale("ru"))
            names.any { label.contains(it) }
        }
        if (match != null) {
            val launch = pm.getLaunchIntentForPackage(match.packageName)
            if (launch != null) {
                startActivity(launch); status.text = "Приложение открыто"; speak("Открываю приложение")
                addHistory("Запуск ${pm.getApplicationLabel(match)}", "Выполнено"); return
            }
        }
        status.text = "Приложение не найдено"; speak("Не нашёл это приложение")
    }

    private fun openSettings(action: String, message: String) {
        try {
            startActivity(Intent(action)); status.text = message; speak(message); addHistory(message, "Выполнено")
        } catch (_: Exception) { status.text = "Действие недоступно"; speak("Действие недоступно") }
    }

    private fun setAlarmFrom(command: String) {
        val match = Regex("(\\d{1,2})[:.](\\d{2})").find(command)
        if (match == null) {
            status.text = "Скажи время, например: будильник на 7:30"
            speak("Назови время, например семь тридцать"); return
        }
        val hour = match.groupValues[1].toIntOrNull() ?: return
        val minute = match.groupValues[2].toIntOrNull() ?: return
        if (hour !in 0..23 || minute !in 0..59) { status.text = "Некорректное время"; return }
        try {
            val i = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                putExtra(AlarmClock.EXTRA_HOUR, hour)
                putExtra(AlarmClock.EXTRA_MINUTES, minute)
                putExtra(AlarmClock.EXTRA_MESSAGE, "VOX")
                putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            }
            startActivity(i); status.text = "Передал будильник системным часам"
            speak("Открываю создание будильника на $hour $minute")
            addHistory("Будильник $hour:$minute", "Передан системным часам")
        } catch (_: Exception) { status.text = "Не удалось открыть приложение часов" }
    }

    private fun enableFloating() {
        if (!Settings.canDrawOverlays(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            Toast.makeText(this, "Разреши VOX показываться поверх других приложений", Toast.LENGTH_LONG).show()
        } else {
            startService(Intent(this, FloatingService::class.java))
            Toast.makeText(this, "Плавающая кнопка VOX включена", Toast.LENGTH_SHORT).show()
        }
    }

    private fun addHistory(command: String, result: String) {
        val old = prefs.getString("history", "") ?: ""
        val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
        val line = "$time • $command → $result"
        prefs.edit().putString("history", (line + "\n" + old).lines().take(20).joinToString("\n")).apply()
        refreshHistory()
    }

    private fun refreshHistory() {
        if (::history.isInitialized) history.text = prefs.getString("history", "Пока команд нет")?.ifBlank { "Пока команд нет" }
    }

    private fun speak(text: String) { tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "vox-${System.currentTimeMillis()}") }
    override fun onInit(code: Int) { if (code == TextToSpeech.SUCCESS) tts?.language = Locale("ru", "RU") }
    private fun hasAudioPermission() = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    private fun requestAudioPermission() { if (!hasAudioPermission()) requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 100) }
    override fun onRequestPermissionsResult(r: Int, p: Array<out String>, g: IntArray) {
        super.onRequestPermissionsResult(r, p, g)
        if (r == 100 && g.firstOrNull() == PackageManager.PERMISSION_GRANTED) status.text = "Микрофон разрешён. VOX готов."
    }
    override fun onDestroy() { speech?.destroy(); tts?.shutdown(); super.onDestroy() }

    private fun section(s: String) = label(s, 12f, cyan).apply {
        typeface = Typeface.DEFAULT_BOLD; setPadding(0, dp(18), 0, dp(10))
    }
    private fun infoCard(s: String) = TextView(this).apply {
        text = s; textSize = 13f; setTextColor(white); setPadding(dp(14), dp(14), dp(14), dp(14))
        background = rounded(panel, 14); layoutParams = lp(-1, -2, bottom = 7)
    }
    private fun label(s: String, size: Float, color: Int) = TextView(this).apply {
        text = s; textSize = size; setTextColor(color)
    }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun lp(w: Int, h: Int, top: Int = 0, bottom: Int = 0) =
        LinearLayout.LayoutParams(w, if (h == -2) -2 else dp(h)).apply { topMargin = dp(top); bottomMargin = dp(bottom) }
    private fun rounded(color: Int, radius: Int) = android.graphics.drawable.GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat()
    }
}
