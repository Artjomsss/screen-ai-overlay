package com.example.screenai

import android.content.Context
import android.graphics.Bitmap
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File

/**
 * Распознавание текста на устройстве через Tesseract.
 * ML Kit для кириллицы не подходит, поэтому Tesseract с языками rus + eng.
 * Файлы языков (*.traineddata) скачиваются Gradle-задачей при сборке в assets/tessdata.
 */
class TextRecognizer(private val ctx: Context) {
    companion object {
        private val LANGS = listOf("rus", "eng")
    }

    private var api: TessBaseAPI? = null

    @Synchronized
    fun recognize(bitmap: Bitmap): String {
        val a = api ?: init().also { api = it }
        a.setImage(bitmap)
        val text = a.utF8Text ?: ""
        a.clear()
        return text.trim()
    }

    private fun init(): TessBaseAPI {
        val base = File(ctx.filesDir, "tesseract")
        val dir = File(base, "tessdata").also { it.mkdirs() }
        for (lang in LANGS) {
            val f = File(dir, "$lang.traineddata")
            if (!f.exists()) {
                ctx.assets.open("tessdata/$lang.traineddata").use { i ->
                    f.outputStream().use { o -> i.copyTo(o) }
                }
            }
        }
        val a = TessBaseAPI()
        if (!a.init(base.absolutePath, LANGS.joinToString("+"))) {
            a.recycle()
            throw IllegalStateException("не удалось загрузить языки OCR")
        }
        a.setPageSegMode(TessBaseAPI.PageSegMode.PSM_AUTO)
        return a
    }

    @Synchronized
    fun release() {
        api?.recycle()
        api = null
    }
}
