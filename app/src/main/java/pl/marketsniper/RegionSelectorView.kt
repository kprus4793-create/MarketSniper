package pl.marketsniper

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View

/** Pełnoekranowa warstwa: przeciągnij palcem prostokąt obejmujący listę ofert. */
@SuppressLint("ViewConstructor")
class RegionSelectorView(
    context: Context,
    private val screenWidth: Int,
    private val screenHeight: Int,
    private val hint: Int,
    private val onDone: (Region?) -> Unit
) : View(context) {
    private val border = Paint().apply { color = Color.GREEN; style = Paint.Style.STROKE; strokeWidth = 6f }
    private val label = Paint().apply { color = Color.WHITE; textSize = 44f; textAlign = Paint.Align.CENTER }
    private var startX = 0f
    private var startY = 0f
    private val rect = RectF()
    private val rawRect = RectF()

    init { setBackgroundColor(0x88000000.toInt()) }

    override fun onDraw(canvas: Canvas) {
        canvas.drawText(context.getString(hint), width / 2f, height * 0.12f, label)
        canvas.drawRect(rect, border)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val offsetX = event.rawX - event.x
        val offsetY = event.rawY - event.y
        when (event.action) {
            MotionEvent.ACTION_DOWN -> { startX = event.rawX; startY = event.rawY }
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                rawRect.set(minOf(startX, event.rawX), minOf(startY, event.rawY),
                    maxOf(startX, event.rawX), maxOf(startY, event.rawY))
                rect.set(rawRect)
                rect.offset(-offsetX, -offsetY)
                invalidate()
                if (event.action == MotionEvent.ACTION_UP) {
                    val valid = rawRect.width() > 40 && rawRect.height() > 16
                    onDone(if (valid) Region(
                        (rawRect.left / screenWidth).coerceIn(0f, 1f),
                        (rawRect.top / screenHeight).coerceIn(0f, 1f),
                        (rawRect.right / screenWidth).coerceIn(0f, 1f),
                        (rawRect.bottom / screenHeight).coerceIn(0f, 1f)
                    ) else null)
                }
            }
            MotionEvent.ACTION_CANCEL -> onDone(null)
        }
        return true
    }
}
