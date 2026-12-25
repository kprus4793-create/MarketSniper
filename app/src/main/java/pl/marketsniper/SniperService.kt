package pl.marketsniper

import android.app.Activity
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.widget.Toast
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

class SniperService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    private val tracker = OfferTracker()
    private lateinit var store: Store
    private lateinit var notifier: Notifier
    private var overlay: OverlayController? = null
    private var projection: MediaProjection? = null
    private var capture: ScreenCapture? = null
    private var monitoring = false
    private var busy = false
    private var detections = 0
    private var session = 0
    private var destroyed = false
    private var balance = BalanceTracker()
    private var balanceBusy = false
    private var lastList = ""
    private var lastChange = 0L
    private var reminded = false
    private var intervalMs = 200L

    private val tick = object : Runnable {
        override fun run() {
            if (!monitoring) return
            try {
                scan()
            } catch (e: Exception) {
                busy = false
                overlay?.setStatus(getString(R.string.error, e.message.orEmpty()))
            }
            handler.postDelayed(this, intervalMs)
        }
    }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {}
        override fun onDisplayRemoved(displayId: Int) {}
        override fun onDisplayChanged(displayId: Int) {
            val m = OverlayController.screenMetrics(this@SniperService)
            capture?.resize(m.widthPixels, m.heightPixels, m.densityDpi)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        store = Store(this)
        notifier = Notifier(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (projection != null) {
            overlay?.openPanel()
            return START_NOT_STICKY
        }
        val code = intent?.getIntExtra(EXTRA_CODE, Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
        @Suppress("DEPRECATION")
        val data: Intent? = intent?.getParcelableExtra(EXTRA_DATA)
        if (code != Activity.RESULT_OK || data == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            // Kolejność ważna: najpierw usługa pierwszoplanowa, potem getMediaProjection.
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(1, notifier.serviceNotification(),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
            } else {
                startForeground(1, notifier.serviceNotification())
            }
            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val mp = manager.getMediaProjection(code, data) ?: error("Brak MediaProjection")
            projection = mp
            mp.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() { stopSelf() }
            }, handler)
            val m = OverlayController.screenMetrics(this)
            capture = ScreenCapture(mp, handler).also { it.start(m.widthPixels, m.heightPixels, m.densityDpi) }
            (getSystemService(Context.DISPLAY_SERVICE) as DisplayManager)
                .registerDisplayListener(displayListener, handler)
            overlay = OverlayController(this, store, ::startMonitoring, ::stopMonitoring, ::stopSelf, ::testOcr)
                .also {
                    it.show()
                    it.setStatus(getString(R.string.status_stopped))
                }
        } catch (e: Exception) {
            Toast.makeText(this, getString(R.string.error, e.message.orEmpty()), Toast.LENGTH_LONG).show()
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startMonitoring() {
        if (monitoring) return
        val settings = store.loadSettings()
        val m = OverlayController.screenMetrics(this)
        val problem = when {
            settings.items.none { it.enabled } -> R.string.no_items
            settings.available <= 0 -> R.string.no_budget
            store.loadRegion(m.widthPixels > m.heightPixels) == null -> R.string.no_region
            else -> null
        }
        if (problem != null) {
            overlay?.setStatus(getString(problem))
            return
        }
        tracker.reset()
        balance = BalanceTracker()
        lastList = ""
        reminded = false
        detections = 0
        session++
        monitoring = true
        intervalMs = settings.intervalMs.coerceIn(100, 5000).toLong()
        overlay?.setStatus(getString(R.string.status_running))
        overlay?.minimize()
        handler.post(tick)
    }

    private fun stopMonitoring() {
        monitoring = false
        session++
        handler.removeCallbacks(tick)
        overlay?.clearFrames()
        overlay?.setBubble(null)
        overlay?.setStatus(getString(R.string.status_stopped))
    }

    /** Jeden odczyt bez alertów: pokazuje, co widzi OCR i co rozpoznał parser. */
    private fun testOcr() {
        stopMonitoring()
        overlay?.minimize()
        handler.postDelayed({
            try {
                if (!destroyed) scan(test = true)
            } catch (e: Exception) {
                busy = false
                overlay?.setStatus(getString(R.string.error, e.message.orEmpty()))
                overlay?.openPanel()
            }
        }, 700)
    }

    private fun report(text: Text) {
        if (destroyed) return
        val lines = toLines(text)
        val settings = store.loadSettings()
        val offers = OfferParser.findOffers(lines, settings.items.filter { it.enabled }, settings.layout)
        store.diagnostics = buildString {
            appendLine("Układ: ${settings.layout}")
            appendLine("Rozpoznane oferty: " + offers.joinToString { "${it.name}=${it.price}" }.ifEmpty { "brak" })
            appendLine("Linie OCR (x,y szer×wys):")
            lines.forEach {
                appendLine("${it.left},${it.top} ${it.right - it.left}×${it.height}  ${it.text}")
            }
        }
        overlay?.setStatus(getString(R.string.test_result, lines.size, offers.size))
        overlay?.openPanel()
    }

    private fun toLines(text: Text) = text.textBlocks.flatMap { it.lines }.mapNotNull { line ->
        line.boundingBox?.let { TextLine(line.text, it.left, it.top, it.right, it.bottom) }
    }

    private fun scan(test: Boolean = false) {
        if (busy || overlay?.isSelecting == true) return
        val m = OverlayController.screenMetrics(this)
        val region = store.loadRegion(m.widthPixels > m.heightPixels)
        if (region == null) {
            overlay?.setStatus(getString(R.string.no_region))
            return
        }
        val frame = capture?.frame() ?: return

        val canvas = Canvas(frame)
        val black = Paint().apply { color = Color.BLACK }
        overlay?.occupiedRects()?.forEach { canvas.drawRect(it, black) }

        val x = (region.left * frame.width).toInt().coerceIn(0, frame.width - 1)
        val y = (region.top * frame.height).toInt().coerceIn(0, frame.height - 1)
        val w = ((region.right - region.left) * frame.width).toInt().coerceIn(1, frame.width - x)
        val h = ((region.bottom - region.top) * frame.height).toInt().coerceIn(1, frame.height - y)
        var crop = Bitmap.createBitmap(frame, x, y, w, h)
        // Drobny tekst: powiększenie poprawia odczyt.
        if (w < 700 && h < 1200) crop = Bitmap.createScaledBitmap(crop, w * 2, h * 2, true)

        if (!test) readBalance(frame, m.widthPixels > m.heightPixels)
        // Do przeliczenia współrzędnych z powiększonego wycinka na ekran.
        val scale = crop.width.toFloat() / w
        busy = true
        val started = session
        recognizer.process(InputImage.fromBitmap(crop, 0))
            .addOnSuccessListener {
                if (started == session) {
                    if (test) report(it) else if (monitoring) handle(it, x, y, scale)
                }
            }
            .addOnFailureListener { overlay?.setStatus(getString(R.string.error, it.message.orEmpty())) }
            .addOnCompleteListener { busy = false }
    }

    private fun readBalance(frame: Bitmap, landscape: Boolean) {
        if (balanceBusy) return
        val region = store.loadBalanceRegion(landscape) ?: return
        val x = (region.left * frame.width).toInt().coerceIn(0, frame.width - 1)
        val y = (region.top * frame.height).toInt().coerceIn(0, frame.height - 1)
        val w = ((region.right - region.left) * frame.width).toInt().coerceIn(1, frame.width - x)
        val h = ((region.bottom - region.top) * frame.height).toInt().coerceIn(1, frame.height - y)
        var crop = Bitmap.createBitmap(frame, x, y, w, h)
        // ML Kit potrzebuje odpowiednio dużych liter.
        if (h < 96) crop = Bitmap.createScaledBitmap(crop, w * 96 / h, 96, true)
        val started = session
        val current = balance
        balanceBusy = true
        recognizer.process(InputImage.fromBitmap(crop, 0))
            .addOnSuccessListener { text ->
                if (monitoring && started == session) {
                    current.update(toLines(text).map { it.text })?.let {
                        store.applyBalance(it)
                        overlay?.refresh()
                    }
                }
            }
            .addOnCompleteListener { balanceBusy = false }
    }

    /** Lista bez zmian przez ustawiony czas: jedno krótkie przypomnienie. */
    private fun isStale(lines: List<TextLine>, staleSec: Int): Boolean {
        val now = System.currentTimeMillis()
        val list = lines.joinToString("|") { it.text }
        if (list != lastList) {
            lastList = list
            lastChange = now
            reminded = false
        }
        return staleSec > 0 && now - lastChange >= staleSec * 1000L
    }

    private fun handle(text: Text, originX: Int, originY: Int, scale: Float) {
        if (destroyed) return
        val lines = toLines(text)
        val settings = store.loadSettings()
        val matching = OfferParser.findOffers(lines, settings.items.filter { it.enabled }, settings.layout).filter { offer ->
            val item = settings.items.first { it.name == offer.name }
            offer.price <= item.maxPrice && offer.price <= settings.available
        }
        val ranked = matching.sortedByDescending { offer ->
            OfferParser.discountPercent(offer.price, settings.items.first { it.name == offer.name }.maxPrice)
        }
        val boxes = ranked.mapNotNull { offer ->
            offer.box?.let {
                Rect(originX + (it.left / scale).toInt(), originY + (it.top / scale).toInt(),
                    originX + (it.right / scale).toInt(), originY + (it.bottom / scale).toInt())
            }
        }
        // Ramka od pierwszego odczytu; alert dopiero po potwierdzeniu drugim.
        overlay?.highlight(boxes, maxOf(1200L, intervalMs * 3))
        val fresh = tracker.update(matching, System.currentTimeMillis())
        for (offer in fresh) {
            if (detections >= settings.maxDetections) break
            detections++
            val limit = settings.items.first { it.name == offer.name }.maxPrice
            store.addDetection(offer, limit)
            notifier.offer(offer, OfferParser.discountPercent(offer.price, limit))
            Toast.makeText(this, getString(R.string.offer_toast, offer.name, offer.price),
                Toast.LENGTH_SHORT).show()
        }
        fresh.lastOrNull()?.let {
            vibrate()
            overlay?.setBubble(getString(R.string.bubble_offer, it.name, it.price))
        }
        if (detections >= settings.maxDetections) {
            stopMonitoring()
            // Ostatnia okazja ma nadal być widoczna.
            overlay?.highlight(boxes, 8000)
            overlay?.setStatus(getString(R.string.limit_reached))
        } else {
            if (isStale(lines, settings.staleSec)) {
                overlay?.setStatus(getString(R.string.stale))
                if (!reminded) {
                    reminded = true
                    vibrate()
                }
            } else {
                overlay?.setStatus(getString(R.string.status_scan, lines.size, detections))
            }
        }
    }

    private fun vibrate() {
        @Suppress("DEPRECATION")
        val vibrator = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        vibrator.vibrate(VibrationEffect.createOneShot(350, VibrationEffect.DEFAULT_AMPLITUDE))
    }

    override fun onDestroy() {
        destroyed = true
        running = false
        monitoring = false
        handler.removeCallbacksAndMessages(null)
        (getSystemService(Context.DISPLAY_SERVICE) as DisplayManager)
            .unregisterDisplayListener(displayListener)
        overlay?.destroy()
        capture?.release()
        projection?.stop()
        recognizer.close()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_CODE = "code"
        const val EXTRA_DATA = "data"
        /** Czy nakładka już działa (nowa zgoda na przechwytywanie zerwałaby sesję). */
        var running = false
            private set
    }
}
