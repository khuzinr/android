package com.padink.tablet

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Hardware-accelerated stylus surface for Xiaomi Pad 8 Pro (Xiaomi Focus Pen).
 * Captures 240Hz batched historical samples, hover coordinates, pressure curve,
 * AXIS_TILT/AXIS_ORIENTATION, barrel button, eraser, and palm rejection.
 */
class StylusSurfaceView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var connection: SuperDisplayConnection? = null
    var palmRejectionEnabled: Boolean = true
    var relativeMode: Boolean = false
    var pressureGamma: Float = 0.9f
    var showVideoStream: Boolean = true
    var onTelemetry: ((pressurePct: Int, tiltX: Int, tiltY: Int, active: Boolean) -> Unit)? = null

    private var activeFrame: Bitmap? = null
    private val frameLock = Any()
    private val srcRect = Rect()
    private val dstRect = RectF()
    private val activeArea = RectF()

    private val bgPaint = Paint().apply { color = Color.parseColor("#0D1015") }
    private val gridPaint = Paint().apply {
        color = Color.argb(26, 255, 255, 255)
        strokeWidth = 2f
    }
    private val borderPaint = Paint().apply {
        color = Color.argb(70, 255, 255, 255)
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    private val reticlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FF6900")
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
    }
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)

    private var hostAspect = 16f / 9f
    private var lastX = 0f
    private var lastY = 0f
    private var cursorX = -1f
    private var cursorY = -1f
    private var cursorPressure = 0f
    private var cursorDown = false
    private var lastTwoFingerY: Float? = null

    fun setHostAspect(width: Int, height: Int) {
        if (width > 0 && height > 0) {
            hostAspect = width.toFloat() / height.toFloat()
            computeActiveArea()
            postInvalidate()
        }
    }

    fun updateVideoFrame(bmp: Bitmap) {
        synchronized(frameLock) {
            activeFrame = bmp
        }
        postInvalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        computeActiveArea()
    }

    private fun computeActiveArea() {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val viewAspect = w / h
        if (viewAspect > hostAspect) {
            val drawW = h * hostAspect
            val left = (w - drawW) * 0.5f
            activeArea.set(left, 0f, left + drawW, h)
        } else {
            val drawH = w / hostAspect
            val top = (h - drawH) * 0.5f
            activeArea.set(0f, top, w, top + drawH)
        }
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        var drewVideo = false
        if (showVideoStream) {
            synchronized(frameLock) {
                val bmp = activeFrame
                if (bmp != null && !bmp.isRecycled) {
                    srcRect.set(0, 0, bmp.width, bmp.height)
                    dstRect.set(activeArea)
                    canvas.drawBitmap(bmp, srcRect, dstRect, bitmapPaint)
                    drewVideo = true
                }
            }
        }

        if (!drewVideo) {
            // Clean tactile Wacom-style active area grid
            val step = 48f
            var gx = activeArea.left + step
            while (gx < activeArea.right) {
                var gy = activeArea.top + step
                while (gy < activeArea.bottom) {
                    canvas.drawPoint(gx, gy, gridPaint)
                    gy += step
                }
                gx += step
            }
            canvas.drawRoundRect(activeArea, 16f, 16f, borderPaint)
        }

        // Subtle live stylus reticle
        if (cursorX >= 0f && cursorY >= 0f) {
            val radius = if (cursorDown) 8f + cursorPressure * 24f else 10f
            canvas.drawCircle(cursorX, cursorY, radius, reticlePaint)
        }
    }

    override fun onHoverEvent(event: MotionEvent): Boolean {
        val tool = event.getToolType(0)
        if (tool != MotionEvent.TOOL_TYPE_STYLUS && tool != MotionEvent.TOOL_TYPE_ERASER) {
            return super.onHoverEvent(event)
        }
        val action = when (event.actionMasked) {
            MotionEvent.ACTION_HOVER_EXIT -> PadInkProtocol.ACTION_HOVER_EXIT
            else -> PadInkProtocol.ACTION_HOVER
        }
        emitSample(
            action = action,
            rawX = event.x,
            rawY = event.y,
            rawPressure = 0f,
            tilt = event.getAxisValue(MotionEvent.AXIS_TILT),
            orientation = event.getAxisValue(MotionEvent.AXIS_ORIENTATION),
            toolType = tool,
            buttonState = event.buttonState
        )
        if (action == PadInkProtocol.ACTION_HOVER_EXIT) {
            cursorX = -1f
            cursorY = -1f
        } else {
            cursorX = event.x
            cursorY = event.y
            cursorDown = false
        }
        invalidate()
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val pointerCount = event.pointerCount
        val primaryTool = event.getToolType(0)
        val isStylus = primaryTool == MotionEvent.TOOL_TYPE_STYLUS || primaryTool == MotionEvent.TOOL_TYPE_ERASER

        // Two-finger vertical scroll gesture on Windows
        if (!isStylus && pointerCount == 2) {
            val midY = (event.getY(0) + event.getY(1)) * 0.5f
            when (event.actionMasked) {
                MotionEvent.ACTION_POINTER_DOWN -> lastTwoFingerY = midY
                MotionEvent.ACTION_MOVE -> {
                    val prev = lastTwoFingerY
                    if (prev != null) {
                        val dy = ((midY - prev) / 14f).toInt()
                        if (dy != 0) {
                            connection?.send(PadInkProtocol.encodeScrollPacket(0, dy))
                            lastTwoFingerY = midY
                        }
                    }
                }
                MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    lastTwoFingerY = null
                }
            }
            return true
        }

        // Hardware Palm Rejection: ignore single finger/wrist when enabled
        if (!isStylus && palmRejectionEnabled) {
            return true
        }

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = event.x
                lastY = event.y
                cursorDown = true
                emitSample(
                    action = PadInkProtocol.ACTION_DOWN,
                    rawX = event.x,
                    rawY = event.y,
                    rawPressure = if (isStylus) event.pressure else 0.6f,
                    tilt = event.getAxisValue(MotionEvent.AXIS_TILT),
                    orientation = event.getAxisValue(MotionEvent.AXIS_ORIENTATION),
                    toolType = primaryTool,
                    buttonState = event.buttonState
                )
            }
            MotionEvent.ACTION_MOVE -> {
                // Flush full 240Hz batched historical stylus samples from Xiaomi Pad 8 Pro
                val hSize = event.historySize
                for (h in 0 until hSize) {
                    emitSample(
                        action = PadInkProtocol.ACTION_MOVE,
                        rawX = event.getHistoricalX(0, h),
                        rawY = event.getHistoricalY(0, h),
                        rawPressure = if (isStylus) event.getHistoricalPressure(0, h) else 0.6f,
                        tilt = event.getHistoricalAxisValue(MotionEvent.AXIS_TILT, 0, h),
                        orientation = event.getHistoricalAxisValue(MotionEvent.AXIS_ORIENTATION, 0, h),
                        toolType = primaryTool,
                        buttonState = event.buttonState
                    )
                }
                emitSample(
                    action = PadInkProtocol.ACTION_MOVE,
                    rawX = event.x,
                    rawY = event.y,
                    rawPressure = if (isStylus) event.pressure else 0.6f,
                    tilt = event.getAxisValue(MotionEvent.AXIS_TILT),
                    orientation = event.getAxisValue(MotionEvent.AXIS_ORIENTATION),
                    toolType = primaryTool,
                    buttonState = event.buttonState
                )
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                cursorDown = false
                cursorPressure = 0f
                emitSample(
                    action = PadInkProtocol.ACTION_UP,
                    rawX = event.x,
                    rawY = event.y,
                    rawPressure = 0f,
                    tilt = event.getAxisValue(MotionEvent.AXIS_TILT),
                    orientation = event.getAxisValue(MotionEvent.AXIS_ORIENTATION),
                    toolType = primaryTool,
                    buttonState = 0
                )
            }
        }

        cursorX = event.x
        cursorY = event.y
        invalidate()
        return true
    }

    private fun emitSample(
        action: Byte,
        rawX: Float,
        rawY: Float,
        rawPressure: Float,
        tilt: Float,
        orientation: Float,
        toolType: Int,
        buttonState: Int
    ) {
        val curvedP = if (rawPressure <= 0.01f) 0f else rawPressure.coerceIn(0f, 1f).pow(pressureGamma)
        cursorPressure = curvedP
        val (tx, ty) = PadInkProtocol.androidTiltToWindows(tilt, orientation)

        val outX: Float
        val outY: Float
        var flags = 0

        if (relativeMode) {
            flags = flags or PadInkProtocol.FLAG_RELATIVE
            outX = (rawX - lastX) / max(1f, activeArea.width())
            outY = (rawY - lastY) / max(1f, activeArea.height())
            lastX = rawX
            lastY = rawY
        } else {
            outX = ((rawX - activeArea.left) / max(1f, activeArea.width())).coerceIn(0f, 1f)
            outY = ((rawY - activeArea.top) / max(1f, activeArea.height())).coerceIn(0f, 1f)
        }

        if ((buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY) != 0) {
            flags = flags or PadInkProtocol.FLAG_BARREL
        }
        if (toolType == MotionEvent.TOOL_TYPE_ERASER || (buttonState and MotionEvent.BUTTON_STYLUS_SECONDARY) != 0) {
            flags = flags or PadInkProtocol.FLAG_ERASER
        }

        val pkt = PadInkProtocol.encodePenPacket(
            action = action,
            x = outX,
            y = outY,
            pressure = curvedP,
            rotationDeg = ((Math.toDegrees(orientation.toDouble()).toInt() % 360) + 360) % 360,
            tiltXDeg = tx,
            tiltYDeg = ty,
            flags = flags,
            buttons = if (cursorDown) 1 else 0
        )
        connection?.send(pkt)
        onTelemetry?.invoke((curvedP * 100f).toInt(), tx, ty, cursorDown)
    }
}
