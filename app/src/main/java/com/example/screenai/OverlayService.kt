package com.example.screenai

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.app.ServiceCompat
import androidx.core.content.IntentCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

class OverlayService : Service() {

    companion object {
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_DATA = "data"
        private const val ACTION_STOP = "com.example.screenai.STOP"
        private const val CHANNEL_ID = "screen_ai"
        private const val NOTIF_ID = 1
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var wm: WindowManager

    private var projection: MediaProjection? = null
    private var capture: ScreenCapture? = null

    private lateinit var bubble: TextView
    private lateinit var panel: LinearLayout
    private lateinit var answerView: TextView
    private lateinit var input: EditText
    private lateinit var panelParams: WindowManager.LayoutParams
    private var panelAttached = false
    private lateinit var modeBtn: Button
    private val recognizer by lazy { TextRecognizer(applicationContext) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        // Foreground с типом mediaProjection обязателен ДО getMediaProjection
        ServiceCompat.startForeground(
            this, NOTIF_ID, buildNotification(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        )
        if (capture != null) return START_NOT_STICKY // уже запущено

        val code = intent?.getIntExtra(EXTRA_RESULT_CODE, 0) ?: 0
        val data = intent?.let { IntentCompat.getParcelableExtra(it, EXTRA_DATA, Intent::class.java) }
        if (data == null) { stopSelf(); return START_NOT_STICKY }

        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val proj = mpm.getMediaProjection(code, data)
        proj.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { stopSelf() }
        }, handler)
        projection = proj

        val (w, h, dpi) = screenSize()
        capture = ScreenCapture(proj, w, h, dpi, handler)

        buildBubble()
        buildPanel()
        return START_NOT_STICKY
    }

    // ---------- UI ----------

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun buildBubble() {
        bubble = TextView(this).apply {
            text = "AI"
            textSize = 16f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFF4F46E5.toInt())
            }
        }
        val lp = WindowManager.LayoutParams(
            dp(56), dp(56),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(16); y = dp(200)
        }
        bubble.setOnTouchListener(object : View.OnTouchListener {
            var startX = 0; var startY = 0; var touchX = 0f; var touchY = 0f; var moved = false
            override fun onTouch(v: View, e: MotionEvent): Boolean {
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> {
                        startX = lp.x; startY = lp.y; touchX = e.rawX; touchY = e.rawY; moved = false
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (e.rawX - touchX).toInt(); val dy = (e.rawY - touchY).toInt()
                        if (abs(dx) > dp(6) || abs(dy) > dp(6)) moved = true
                        lp.x = startX + dx; lp.y = startY + dy
                        wm.updateViewLayout(bubble, lp)
                    }
                    MotionEvent.ACTION_UP -> if (!moved) openPanel()
                }
                return true
            }
        })
        wm.addView(bubble, lp)
    }

    private fun buildPanel() {
        answerView = TextView(this).apply {
            text = "Задай вопрос про то, что сейчас на экране"
            textSize = 15f
            setTextColor(Color.WHITE)
        }
        val scroll = ScrollView(this).apply { addView(answerView) }
        input = EditText(this).apply {
            hint = "Вопрос (пусто = «что на экране?»)"
            setTextColor(Color.WHITE)
            setHintTextColor(0xFF9CA3AF.toInt())
        }
        val ask = Button(this).apply { text = "Спросить"; setOnClickListener { ask() } }
        val close = Button(this).apply { text = "Закрыть"; setOnClickListener { closePanel() } }
        modeBtn = Button(this).apply {
            text = modeLabel()
            setOnClickListener {
                Prefs.setTextMode(this@OverlayService, !Prefs.isTextMode(this@OverlayService))
                text = modeLabel()
            }
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(ask, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(close, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(8))
            background = GradientDrawable().apply {
                cornerRadius = dp(20).toFloat()
                setColor(0xF01F2937.toInt())
            }
            addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(200)))
            addView(input, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            addView(modeBtn, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            addView(row, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        panelParams = WindowManager.LayoutParams(
            (screenSize().first * 0.92f).toInt(),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dp(24)
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN
        }
    }

    // Панель добавляем/убираем из WindowManager, чтобы она не перехватывала фокус у других приложений
    private fun openPanel() {
        bubble.visibility = View.GONE
        if (!panelAttached) { wm.addView(panel, panelParams); panelAttached = true }
    }

    private fun closePanel() {
        if (panelAttached) { wm.removeView(panel); panelAttached = false }
        bubble.visibility = View.VISIBLE
    }

    // ---------- Логика ----------

    private fun modeLabel() =
        if (Prefs.isTextMode(this)) "Режим: 📝 только текст (OCR)" else "Режим: 📷 скриншот"

    private fun ask() {
        val typed = input.text.toString().trim()
        val key = Prefs.getKey(this)
        if (key.isBlank()) { answerView.text = "Нет API-ключа. Введи его в приложении."; return }
        val textMode = Prefs.isTextMode(this)

        scope.launch {
            // Прячем оверлей, чтобы он не попал на скриншот
            if (panelAttached) { wm.removeView(panel); panelAttached = false }
            delay(450)

            if (textMode) {
                val bmp = withContext(Dispatchers.Default) { capture?.grabBitmap(2000) }
                openPanel()
                if (bmp == null) {
                    answerView.text = "Не удалось получить скриншот. Попробуй ещё раз."
                    return@launch
                }
                answerView.text = "Распознаю текст…"
                input.setText("")
                val res = runCatching { withContext(Dispatchers.Default) { recognizer.recognize(bmp) } }
                bmp.recycle()
                val ocr = res.getOrNull()
                if (ocr == null) {
                    answerView.text = "Ошибка OCR: ${res.exceptionOrNull()?.message}"
                    return@launch
                }
                if (ocr.isBlank()) {
                    answerView.text = "Текст на экране не найден."
                    return@launch
                }
                answerView.text = "Думаю…"
                val q = typed.ifEmpty {
                    "Если в тексте есть вопрос или задание, ответь на него. Иначе кратко опиши, о чём текст."
                }
                val prompt = "Ниже текст, распознанный с экрана (OCR, возможны ошибки распознавания).\n\n" +
                    "$ocr\n\nЗапрос пользователя: $q"
                answerView.text = try {
                    GeminiClient.ask(key, prompt, null)
                } catch (e: Exception) {
                    "Ошибка: ${e.message}"
                }
            } else {
                val jpeg = withContext(Dispatchers.Default) { capture?.grabJpeg() }
                openPanel()
                answerView.text = "Думаю…"
                input.setText("")
                answerView.text = try {
                    if (jpeg == null) "Не удалось получить скриншот. Попробуй ещё раз."
                    else GeminiClient.ask(key, typed.ifEmpty { "Что на экране? Объясни кратко." }, jpeg)
                } catch (e: Exception) {
                    "Ошибка: ${e.message}"
                }
            }
        }
    }

    private fun screenSize(): Triple<Int, Int, Int> {
        val dpi = resources.displayMetrics.densityDpi
        return if (android.os.Build.VERSION.SDK_INT >= 30) {
            val b = wm.maximumWindowMetrics.bounds
            Triple(b.width(), b.height(), dpi)
        } else {
            val m = DisplayMetrics()
            @Suppress("DEPRECATION") wm.defaultDisplay.getRealMetrics(m)
            Triple(m.widthPixels, m.heightPixels, dpi)
        }
    }

    private fun buildNotification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Screen AI", NotificationManager.IMPORTANCE_LOW)
        )
        val stop = PendingIntent.getService(
            this, 0, Intent(this, OverlayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("Screen AI работает")
            .setContentText("Нажми «Стоп», чтобы выключить")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .addAction(Notification.Action.Builder(null, "Стоп", stop).build())
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        scope.cancel()
        if (panelAttached) runCatching { wm.removeView(panel) }
        if (::bubble.isInitialized) runCatching { wm.removeView(bubble) }
        capture?.release()
        runCatching { recognizer.release() }
        projection?.stop()
        super.onDestroy()
    }
}
