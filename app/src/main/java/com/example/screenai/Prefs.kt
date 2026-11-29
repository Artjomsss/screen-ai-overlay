package com.example.screenai

import android.content.Context

object Prefs {
    private const val FILE = "screen_ai"
    private const val KEY_API = "gemini_api_key"

    fun getKey(ctx: Context): String =
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY_API, "") ?: ""

    fun setKey(ctx: Context, key: String) {
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(KEY_API, key).apply()
    }
}
