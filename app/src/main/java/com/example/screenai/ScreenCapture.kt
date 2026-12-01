package com.example.screenai

import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Handler
import java.io.ByteArrayOutputStream

/**
 * Держит постоянный VirtualDisplay (на Android 14+ его можно создать только один раз
 * на токен) и хранит последний кадр.
 */
class ScreenCapture(
    projection: MediaProjection,
    private val width: Int,
    private val height: Int,
    dpi: Int,
    handler: Handler
) {
    private val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3)
    private var last: Image? = null
    private val display: VirtualDisplay

    init {
        reader.setOnImageAvailableListener({ r ->
            val img = try { r.acquireLatestImage() } catch (e: Exception) { null }
                ?: return@setOnImageAvailableListener
            synchronized(this) {
                last?.close()
                last = img
            }
        }, handler)
        display = projection.createVirtualDisplay(
            "screen-ai", width, height, dpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface, null, handler
        )
    }

    /** Последний кадр как Bitmap, уменьшенный так, чтобы большая сторона была <= maxSide */
    @Synchronized
    fun grabBitmap(maxSide: Int = 1280): Bitmap? {
        val img = last ?: return null
        val plane = img.planes[0]
        plane.buffer.rewind()
        val rowPixels = plane.rowStride / plane.pixelStride
        val full = Bitmap.createBitmap(rowPixels, img.height, Bitmap.Config.ARGB_8888)
        full.copyPixelsFromBuffer(plane.buffer)
        val cropped = Bitmap.createBitmap(full, 0, 0, img.width, img.height)
        if (cropped !== full) full.recycle()

        val scale = maxSide.toFloat() / maxOf(cropped.width, cropped.height)
        return if (scale < 1f) {
            Bitmap.createScaledBitmap(cropped, (cropped.width * scale).toInt(), (cropped.height * scale).toInt(), true)
                .also { cropped.recycle() }
        } else cropped
    }

    fun grabJpeg(maxSide: Int = 1280, quality: Int = 80): ByteArray? {
        val bmp = grabBitmap(maxSide) ?: return null
        val bos = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, quality, bos)
        bmp.recycle()
        return bos.toByteArray()
    }

    @Synchronized
    fun release() {
        last?.close()
        last = null
        display.release()
        reader.close()
    }
}
