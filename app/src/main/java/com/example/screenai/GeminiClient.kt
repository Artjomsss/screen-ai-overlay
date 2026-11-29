package com.example.screenai

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object GeminiClient {
    // Модели по порядку: если первая недоступна или перегружена, пробуем следующую
    private val MODELS = listOf(
        "gemini-3.8-flash",
        "gemini-3.8-flash-lite",
        "gemini-flash-latest"
    )
    private const val RETRIES_PER_MODEL = 2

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
                .toString()

            var lastError = "Неизвестная ошибка"
            for (model in MODELS) {
                for (attempt in 1..RETRIES_PER_MODEL) {
                    val (code, text) = try {
                        request(apiKey, model, body)
                    } catch (e: Exception) {
                        lastError = "Сеть: ${e.message}"
                        delay(1500)
                        continue
                    }
                    if (code in 200..299) {
                        return@withContext parseAnswer(text)
                    }
                    lastError = "Ошибка $code ($model): " + errorMessage(text)
                    when (code) {
                        404 -> break                       // модель недоступна, сразу следующая
                        429, 500, 503 -> delay(2000L * attempt) // перегрузка, ждём и повторяем
                        else -> return@withContext lastError // 400/401/403: ключ или запрос, повтор не поможет
                    }
                }
            }
            lastError
        }

    private fun request(apiKey: String, model: String, body: String): Pair<Int, String> {
        val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 60_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("x-goog-api-key", apiKey)
        }
        try {
            conn.outputStream.use { it.write(body.toByteArray()) }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() } ?: ""
            return code to text
        } finally {
            conn.disconnect()
        }
    }

    private fun parseAnswer(json: String): String = try {
        val out = JSONObject(json).getJSONArray("candidates").getJSONObject(0)
            .getJSONObject("content").getJSONArray("parts")
        buildString {
            for (i in 0 until out.length()) append(out.getJSONObject(i).optString("text"))
        }.ifBlank { "Пустой ответ от модели" }
    } catch (e: Exception) {
        "Не удалось разобрать ответ модели"
    }

    private fun errorMessage(json: String): String =
        runCatching { JSONObject(json).getJSONObject("error").getString("message") }
            .getOrDefault(json.take(200))
}
