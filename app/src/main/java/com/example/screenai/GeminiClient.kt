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
    private val MODELS = listOf(
        "gemini-3.8-flash",
        "gemini-3.8-flash-lite",
        "gemini-flash-latest"
    )

    private const val SYSTEM_PROMPT =
        "Ты ИИ-ассистент в оверлее поверх телефона. Тебе приходит скриншот экрана пользователя " +
        "и его вопрос. Отвечай кратко и по делу, на языке вопроса."

    suspend fun ask(apiKey: String, question: String, screenshotJpeg: ByteArray?): String =
        withContext(Dispatchers.IO) {
            val imageB64 = screenshotJpeg?.let { Base64.encodeToString(it, Base64.NO_WRAP) }
            var lastError = "Неизвестная ошибка"
            var quota = false

            for (model in MODELS) {
                var thinking = true
                var attempt = 0
                while (attempt < 2) {
                    attempt++
                    val body = buildBody(question, imageB64, thinking).toString()
                    val (code, text) = try {
                        request(apiKey, model, body)
                    } catch (e: Exception) {
                        lastError = "Сеть: ${e.message}"
                        continue
                    }
                    when {
                        code in 200..299 -> return@withContext parseAnswer(text)
                        code == 400 && thinking && text.contains("think", ignoreCase = true) -> {
                            thinking = false   // модель не знает thinkingLevel, пробуем без него
                            attempt--
                        }
                        code == 404 || code == 429 -> {
                            if (code == 429) quota = true
                            lastError = "Ошибка $code ($model): " + errorMessage(text)
                            break              // сразу следующая модель
                        }
                        code == 500 || code == 503 -> {
                            lastError = "Ошибка $code ($model): " + errorMessage(text)
                            delay(500)
                        }
                        else -> return@withContext "Ошибка $code ($model): " + errorMessage(text)
                    }
                }
            }
            if (quota) "Лимит запросов исчерпан. Попробуй позже или смени ключ.\n\n$lastError" else lastError
        }

    private fun buildBody(question: String, imageB64: String?, thinking: Boolean): JSONObject {
        val parts = JSONArray().put(JSONObject().put("text", question))
        if (imageB64 != null) {
            parts.put(
                JSONObject().put(
                    "inline_data",
                    JSONObject().put("mime_type", "image/jpeg").put("data", imageB64)
                )
            )
        }
        val body = JSONObject()
            .put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", SYSTEM_PROMPT))))
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
        if (thinking) {
            body.put(
                "generationConfig",
                JSONObject().put("thinkingConfig", JSONObject().put("thinkingLevel", "low"))
            )
        }
        return body
    }

    private fun request(apiKey: String, model: String, body: String): Pair<Int, String> {
        val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 10_000
            readTimeout = 25_000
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
