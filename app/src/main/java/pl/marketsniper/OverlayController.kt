package pl.marketsniper

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.TextView
import java.text.DateFormat
import java.util.Date

/** Pływająca ikona, panel i wybór obszaru. Wszystkie metody wywoływać z wątku głównego. */
class OverlayController(
    base: Context,
    private val store: Store,
    private val onStart: () -> Unit,
    private val onStop: () -> Unit,
    private val onExit: () -> Unit,
    private val onTest: () -> Unit
) {
    private val context = ContextThemeWrapper(base, R.style.Theme_MarketSniper)
    private val windows = base.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val inflater = LayoutInflater.from(context)

    private val bubble: View = inflater.inflate(R.layout.overlay_bubble, null)
    private val panel: View = inflater.inflate(R.layout.overlay_panel, null)
    private var selector: View? = null
    private val bubbleParams = params(24, 200)
    private val panelParams = params(24, 200)
    private var status = ""
    private val frames = mutableListOf<View>()
    private var shownBoxes: List<Rect> = emptyList()
    private val hideFrames = Runnable { clearFrames() }
    private val handler = Handler(Looper.getMainLooper())

    val isSelecting get() = selector != null

    fun show() {
        drag(bubble, bubble, bubbleParams) { openPanel() }
        drag(panel.findViewById(R.id.panelHeader), panel, panelParams) {}
        panel.findViewById<View>(R.id.btnMinimize).setOnClickListener { minimize() }
        panel.findViewById<View>(R.id.btnStart).setOnClickListener { onStart() }
        panel.findViewById<View>(R.id.btnStop).setOnClickListener { onStop() }
        panel.findViewById<View>(R.id.btnRegion).setOnClickListener { selectRegion() }
        panel.findViewById<View>(R.id.btnTest).setOnClickListener { onTest() }
        panel.findViewById<View>(R.id.btnBalance).setOnClickListener { selectRegion(balance = true) }
        panel.findViewById<View>(R.id.btnExit).setOnClickListener { onExit() }
        windows.addView(bubble, bubbleParams)
    }

    fun openPanel() {
        if (panel.isAttachedToWindow || isSelecting) return
        setBubble(null)
        panelParams.x = bubbleParams.x
        panelParams.y = bubbleParams.y
        remove(bubble)
        windows.addView(panel, panelParams)
        refresh()
    }

    /**
     * Zielone ramki wokół okazji. Nie przyjmują dotyku; alpha poniżej 0.8 jest wymagana,
     * żeby Android 12+ przepuścił stuknięcie do gry pod spodem.
     */
    fun highlight(boxes: List<Rect>, durationMs: Long) {
        // Te same miejsca: tylko przedłuż, bez migotania przy szybkim skanowaniu.
        if (frames.isNotEmpty() && sameBoxes(boxes, shownBoxes)) {
            handler.removeCallbacks(hideFrames)
            handler.postDelayed(hideFrames, durationMs)
            return
        }
        clearFrames()
        shownBoxes = boxes
        val pad = (12 * context.resources.displayMetrics.density).toInt()
        boxes.forEachIndexed { index, box ->
            val view = View(context)
            // Pierwsza ramka (największy rabat) jest złota.
            view.setBackgroundResource(if (index == 0) R.drawable.bg_highlight_best else R.drawable.bg_highlight)
            val p = params(box.left - pad, box.top - pad).apply {
                width = box.width() + 2 * pad
                height = box.height() + 2 * pad
                flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                alpha = 0.7f
            }
            windows.addView(view, p)
            frames += view
        }
        handler.postDelayed(hideFrames, durationMs)
    }

    private fun sameBoxes(a: List<Rect>, b: List<Rect>) = a.size == b.size && a.zip(b).all { (x, y) ->
        kotlin.math.abs(x.left - y.left) < 8 && kotlin.math.abs(x.top - y.top) < 8
    }

    fun clearFrames() {
        handler.removeCallbacks(hideFrames)
        frames.forEach { remove(it) }
        frames.clear()
    }

    /** Ostatnia okazja na pływającej ikonie; null przywraca samą ikonę. */
    fun setBubble(text: String?) {
        (bubble as TextView).text = text ?: context.getString(R.string.bubble)
    }

    fun minimize() {
        bubbleParams.x = panelParams.x
        bubbleParams.y = panelParams.y
        remove(panel)
        if (!bubble.isAttachedToWindow) windows.addView(bubble, bubbleParams)
    }

    fun setStatus(text: String) {
        status = text
        refresh()
    }

    fun refresh() {
        panel.findViewById<TextView>(R.id.txtStatus).text = status
        val s = store.loadSettings()
        panel.findViewById<TextView>(R.id.txtBudget).text =
            context.getString(R.string.budget_line, s.budget, s.currency)
        val time = DateFormat.getTimeInstance(DateFormat.MEDIUM)
        val recent = store.loadHistory().take(5)
        panel.findViewById<TextView>(R.id.txtOffers).text =
            if (recent.isEmpty()) context.getString(R.string.no_offers)
            else recent.joinToString("\n") { "${time.format(Date(it.time))}  ${it.name}: ${it.price}" }
    }

    /** Prostokąty własnych okien, zamalowywane przed OCR, żeby nie czytać samych siebie. */
    fun occupiedRects(): List<Rect> = listOf(bubble, panel).filter { it.isAttachedToWindow }.map {
        val position = IntArray(2)
        it.getLocationOnScreen(position)
        Rect(position[0], position[1], position[0] + it.width, position[1] + it.height)
    }

    fun selectRegion(balance: Boolean = false) {
        if (isSelecting) return
        onStop()
        clearFrames()
        remove(panel)
        remove(bubble)
        val metrics = screenMetrics(context)
        val view = RegionSelectorView(context, metrics.widthPixels, metrics.heightPixels,
            if (balance) R.string.select_balance_hint else R.string.select_region_hint) { region ->
            selector?.let { remove(it) }
            selector = null
            if (region != null) {
                val landscape = metrics.widthPixels > metrics.heightPixels
                if (balance) store.saveBalanceRegion(landscape, region) else store.saveRegion(landscape, region)
                status = context.getString(R.string.region_saved)
            }
            openPanel()
        }
        val full = params(0, 0).apply {
            width = WindowManager.LayoutParams.MATCH_PARENT
            height = WindowManager.LayoutParams.MATCH_PARENT
            flags = flags or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        }
        selector = view
        windows.addView(view, full)
    }

    fun destroy() {
        clearFrames()
        selector?.let { remove(it) }
        selector = null
        remove(panel)
        remove(bubble)
    }

    private fun remove(view: View) {
        if (view.isAttachedToWindow) windows.removeViewImmediate(view)
    }

    private fun params(x: Int, y: Int) = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        this.x = x
        this.y = y
        if (Build.VERSION.SDK_INT >= 28) {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun drag(handle: View, window: View, p: WindowManager.LayoutParams, onClick: () -> Unit) {
        val slop = ViewConfiguration.get(context).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        handle.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX; downY = event.rawY; startX = p.x; startY = p.y; moved = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (moved || kotlin.math.abs(dx) > slop || kotlin.math.abs(dy) > slop) {
                        moved = true
                        p.x = startX + dx.toInt()
                        p.y = startY + dy.toInt()
                        if (window.isAttachedToWindow) windows.updateViewLayout(window, p)
                    }
                }
                MotionEvent.ACTION_UP -> if (!moved) onClick()
            }
            true
        }
    }

    companion object {
        @Suppress("DEPRECATION")
        fun screenMetrics(context: Context): DisplayMetrics {
            val manager = context.getSystemService(Context.DISPLAY_SERVICE) as android.hardware.display.DisplayManager
            return DisplayMetrics().also {
                manager.getDisplay(android.view.Display.DEFAULT_DISPLAY).getRealMetrics(it)
            }
        }
    }
}
