package com.example.screenai

import android.content.Context

object Prefs {
    private const val FILE = "screen_ai"
    private const val KEY_API = "gemini_api_key"
    private const val KEY_TEXT_MODE = "text_mode"

    private fun sp(ctx: Context) = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun getKey(ctx: Context): String = sp(ctx).getString(KEY_API, "") ?: ""
    fun setKey(ctx: Context, key: String) = sp(ctx).edit().putString(KEY_API, key).apply()

    /** true = распознаём текст (OCR) и шлём ИИ только текст; false = шлём скриншот */
    fun isTextMode(ctx: Context): Boolean = sp(ctx).getBoolean(KEY_TEXT_MODE, false)
    fun setTextMode(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean(KEY_TEXT_MODE, v).apply()
}
