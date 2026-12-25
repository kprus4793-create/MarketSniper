package pl.marketsniper

import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Handler

/** Jedna sesja MediaProjection = jeden VirtualDisplay (wymóg Androida 14). */
class ScreenCapture(private val projection: MediaProjection, private val handler: Handler) {
    private var reader: ImageReader? = null
    private var display: VirtualDisplay? = null
    private var width = 0
    private var height = 0
    private var last: Bitmap? = null

    fun start(w: Int, h: Int, dpi: Int) {
        width = w
        height = h
        reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        display = projection.createVirtualDisplay(
            "MarketSniper", w, h, dpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader!!.surface, null, handler
        )
    }

    fun resize(w: Int, h: Int, dpi: Int) {
        if (w == width && h == height) return
        width = w
        height = h
        val old = reader
        reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        display?.resize(w, h, dpi)
        display?.surface = reader?.surface
        old?.close()
        last = null
    }

    /** Kopia ostatniej klatki. Przy nieruchomym ekranie Android nie wysyła nowych, więc ją pamiętamy. */
    fun frame(): Bitmap? {
        val image = reader?.acquireLatestImage()
        if (image != null) {
            image.use {
                val plane = it.planes[0]
                val rowWidth = plane.rowStride / plane.pixelStride
                val padded = Bitmap.createBitmap(rowWidth, it.height, Bitmap.Config.ARGB_8888)
                padded.copyPixelsFromBuffer(plane.buffer)
                last = Bitmap.createBitmap(padded, 0, 0, it.width, it.height)
            }
        }
        return last?.copy(Bitmap.Config.ARGB_8888, true)
    }

    fun release() {
        display?.release()
        reader?.close()
        display = null
        reader = null
        last = null
    }
}
