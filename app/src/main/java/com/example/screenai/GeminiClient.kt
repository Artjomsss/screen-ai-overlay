package com.example.screenai

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object GeminiClient {
    // Модель можно сменить на любую vision-модель Gemini
    const val MODEL = "gemini-3.8-flash"

    private const val SYSTEM_PROMPT =
        "Ты ИИ-ассистент в оверлее поверх телефона. Тебе приходит скриншот экрана пользователя " +
        "и его вопрос. Отвечай кратко и по делу, на языке вопроса."

    suspend fun ask(apiKey: String, question: String, screenshotJpeg: ByteArray?): String =
        withContext(Dispatchers.IO) {
            val parts = JSONArray().put(JSONObject().put("text", question))
            if (screenshotJpeg != null) {
                parts.put(
                    JSONObject().put(
                        "inline_data",
                        JSONObject()
                            .put("mime_type", "image/jpeg")
                            .put("data", Base64.encodeToString(screenshotJpeg, Base64.NO_WRAP))
                    )
                )
            }
            val body = JSONObject()
                .put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", SYSTEM_PROMPT))))
                .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))

            val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$MODEL:generateContent")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15_000
                readTimeout = 60_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("x-goog-api-key", apiKey)
            }
            try {
                conn.outputStream.use { it.write(body.toString().toByteArray()) }
                val code = conn.responseCode
                val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()?.use { it.readText() } ?: ""
                if (code !in 200..299) {
                    val msg = runCatching { JSONObject(text).getJSONObject("error").getString("message") }
                        .getOrDefault(text)
                    return@withContext "Ошибка $code: $msg"
                }
                val out = JSONObject(text).getJSONArray("candidates").getJSONObject(0)
                    .getJSONObject("content").getJSONArray("parts")
                buildString {
                    for (i in 0 until out.length()) append(out.getJSONObject(i).optString("text"))
                }.ifBlank { "Пустой ответ от модели" }
            } finally {
                conn.disconnect()
            }
        }
}
