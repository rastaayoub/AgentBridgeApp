package com.agent.bridge

import android.app.Service
import android.content.Context
import android.graphics.*
import android.graphics.Paint.Style
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.Animation
import android.view.animation.Transformation
import com.google.gson.JsonObject
import timber.log.Timber
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.PixelFormat

class OverlayManager(private val service: Service) {

    private val windowManager = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var overlayView: OverlayView? = null
    private val displayMetrics = DisplayMetrics()
    private val handler = Handler(Looper.getMainLooper())
    private var isVisible = false

    private val layoutParams = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.MATCH_PARENT,
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            WindowManager.LayoutParams.TYPE_SYSTEM_ALERT
        },
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
            or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
            or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.START
    }

    init {
        windowManager.defaultDisplay.getRealMetrics(displayMetrics)
        createOverlayView()
    }

    private fun createOverlayView() {
        overlayView = OverlayView(service, displayMetrics)
    }

    fun show() {
        if (!isVisible && overlayView != null) {
            try {
                windowManager.addView(overlayView, layoutParams)
                isVisible = true
                Timber.i("Overlay shown")
            } catch (e: Exception) {
                Timber.e(e, "Failed to show overlay")
            }
        }
    }

    fun hide() {
        if (isVisible && overlayView != null) {
            try {
                windowManager.removeView(overlayView)
                isVisible = false
                Timber.i("Overlay hidden")
            } catch (e: Exception) {
                Timber.e(e, "Failed to hide overlay")
            }
        }
    }

    fun clear() {
        overlayView?.clear()
    }

    fun draw(type: String, data: JsonObject) {
        handler.post {
            when (type) {
                "circle" -> drawCircle(data)
                "text" -> drawText(data)
                "arrow" -> drawArrow(data)
                "rect" -> drawRect(data)
                "highlight" -> drawHighlight(data)
                "line" -> drawLine(data)
                "point" -> drawPoint(data)
            }
        }
    }

    fun animate(type: String, data: JsonObject) {
        handler.post {
            when (type) {
                "pulse" -> animatePulse(data)
                "ripple" -> animateRipple(data)
                "fade" -> animateFade(data)
                "scale" -> animateScale(data)
            }
        }
    }

    private fun drawCircle(data: JsonObject) {
        val x = data.get("x")?.asFloat ?: 0f
        val y = data.get("y")?.asFloat ?: 0f
        val radius = data.get("radius")?.asFloat ?: 50f
        val color = parseColor(data.get("color")?.asInt ?: 0xFFFF0000)
        val strokeWidth = data.get("stroke_width")?.asFloat ?: 4f
        val filled = data.get("filled")?.asBoolean ?: false
        val duration = data.get("duration")?.asLong ?: 0L

        overlayView?.addCircle(x, y, radius, color, strokeWidth, filled, duration)
    }

    private fun drawText(data: JsonObject) {
        val text = data.get("text")?.asString ?: ""
        val x = data.get("x")?.asFloat ?: 0f
        val y = data.get("y")?.asFloat ?: 0f
        val color = parseColor(data.get("color")?.asInt ?: 0xFFFFFFFF)
        val size = data.get("size")?.asFloat ?: 24f
        val duration = data.get("duration")?.asLong ?: 0L
        val background = parseColor(data.get("background")?.asInt ?: 0x00000000)

        overlayView?.addText(text, x, y, color, size, duration, background)
    }

    private fun drawArrow(data: JsonObject) {
        val x1 = data.get("x1")?.asFloat ?: 0f
        val y1 = data.get("y1")?.asFloat ?: 0f
        val x2 = data.get("x2")?.asFloat ?: 0f
        val y2 = data.get("y2")?.asFloat ?: 0f
        val color = parseColor(data.get("color")?.asInt ?: 0xFFFF0000)
        val strokeWidth = data.get("stroke_width")?.asFloat ?: 4f
        val headSize = data.get("head_size")?.asFloat ?: 20f
        val duration = data.get("duration")?.asLong ?: 0L

        overlayView?.addArrow(x1, y1, x2, y2, color, strokeWidth, headSize, duration)
    }

    private fun drawRect(data: JsonObject) {
        val left = data.get("left")?.asFloat ?: 0f
        val top = data.get("top")?.asFloat ?: 0f
        val right = data.get("right")?.asFloat ?: 0f
        val bottom = data.get("bottom")?.asFloat ?: 0f
        val color = parseColor(data.get("color")?.asInt ?: 0xFFFF0000)
        val strokeWidth = data.get("stroke_width")?.asFloat ?: 4f
        val filled = data.get("filled")?.asBoolean ?: false
        val duration = data.get("duration")?.asLong ?: 0L

        overlayView?.addRect(left, top, right, bottom, color, strokeWidth, filled, duration)
    }

    private fun drawHighlight(data: JsonObject) {
        val left = data.get("left")?.asFloat ?: 0f
        val top = data.get("top")?.asFloat ?: 0f
        val right = data.get("right")?.asFloat ?: 0f
        val bottom = data.get("bottom")?.asFloat ?: 0f
        val color = parseColor(data.get("color")?.asInt ?: 0x80FFFF00)
        val strokeWidth = data.get("stroke_width")?.asFloat ?: 6f
        val cornerRadius = data.get("corner_radius")?.asFloat ?: 8f
        val duration = data.get("duration")?.asLong ?: 0L

        overlayView?.addHighlight(left, top, right, bottom, color, strokeWidth, cornerRadius, duration)
    }

    private fun drawLine(data: JsonObject) {
        val x1 = data.get("x1")?.asFloat ?: 0f
        val y1 = data.get("y1")?.asFloat ?: 0f
        val x2 = data.get("x2")?.asFloat ?: 0f
        val y2 = data.get("y2")?.asFloat ?: 0f
        val color = parseColor(data.get("color")?.asInt ?: 0xFFFF0000)
        val strokeWidth = data.get("stroke_width")?.asFloat ?: 2f
        val duration = data.get("duration")?.asLong ?: 0L

        overlayView?.addLine(x1, y1, x2, y2, color, strokeWidth, duration)
    }

    private fun drawPoint(data: JsonObject) {
        val x = data.get("x")?.asFloat ?: 0f
        val y = data.get("y")?.asFloat ?: 0f
        val color = parseColor(data.get("color")?.asInt ?: 0xFFFF0000)
        val radius = data.get("radius")?.asFloat ?: 8f
        val duration = data.get("duration")?.asLong ?: 0L

        overlayView?.addPoint(x, y, radius, color, duration)
    }

    private fun animatePulse(data: JsonObject) {
        val x = data.get("x")?.asFloat ?: 0f
        val y = data.get("y")?.asFloat ?: 0f
        val color = parseColor(data.get("color")?.asInt ?: 0xFFFF0000)
        val maxRadius = data.get("max_radius")?.asFloat ?: 100f
        val duration = data.get("duration")?.asLong ?: 1000L
        val repeat = data.get("repeat")?.asInt ?: 3

        overlayView?.animatePulse(x, y, color, maxRadius, duration, repeat)
    }

    private fun animateRipple(data: JsonObject) {
        val x = data.get("x")?.asFloat ?: 0f
        val y = data.get("y")?.asFloat ?: 0f
        val color = parseColor(data.get("color")?.asInt ?: 0xFFFF0000)
        val maxRadius = data.get("max_radius")?.asFloat ?: 150f
        val duration = data.get("duration")?.asLong ?: 800L
        val repeat = data.get("repeat")?.asInt ?: 2

        overlayView?.animateRipple(x, y, color, maxRadius, duration, repeat)
    }

    private fun animateFade(data: JsonObject) {
        overlayView?.fadeOutAll(data.get("duration")?.asLong ?: 500L)
    }

    private fun animateScale(data: JsonObject) {
    }

    private fun parseColor(colorInt: Int): Int {
        return colorInt
    }

    fun isOverlayPermissionGranted(): Boolean {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
            return android.provider.Settings.canDrawOverlays(service)
        }
        return true
    }

    fun requestOverlayPermission(activity: android.app.Activity, requestCode: Int) {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
            if (!android.provider.Settings.canDrawOverlays(service)) {
                val intent = android.content.Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
                    .apply { data = android.net.Uri.parse("package:${service.packageName}") }
                activity.startActivityForResult(intent, requestCode)
            }
        }
    }
}

class OverlayView(
    context: Context,
    displayMetrics: DisplayMetrics
) : View(context) {

    private val screenWidth = displayMetrics.widthPixels.toFloat()
    private val screenHeight = displayMetrics.heightPixels.toFloat()

    private val elements: MutableList<OverlayElement> = mutableListOf()
    private val paint = Paint().apply {
        isAntiAlias = true
        style = Style.STROKE
        strokeWidth = 4f
    }
    private val textPaint = Paint().apply {
        isAntiAlias = true
        textSize = 24f
    }
    private val fillPaint = Paint().apply {
        isAntiAlias = true
        style = Style.FILL
    }

    private val handler = Handler(Looper.getMainLooper())
    private var animationCallback: (() -> Unit)? = null

    inner class OverlayElement(
        val type: String,
        val x: Float,
        val y: Float,
        val x2: Float = 0f,
        val y2: Float = 0f,
        val radius: Float = 0f,
        val color: Int = 0xFFFF0000,
        val strokeWidth: Float = 4f,
        val filled: Boolean = false,
        val text: String = "",
        val textSize: Float = 24f,
        val backgroundColor: Int = 0,
        val duration: Long = 0,
        val headSize: Float = 20f,
        val cornerRadius: Float = 8f,
        val startTime: Long = System.currentTimeMillis()
    ) {
        var animationProgress: Float = 0f
        var animation: Animation? = null
        var isAnimating = false
    }

    fun addCircle(x: Float, y: Float, radius: Float, color: Int, strokeWidth: Float, filled: Boolean, duration: Long) {
        val element = OverlayElement("circle", x, y, 0f, 0f, radius, color, strokeWidth, filled, duration = duration)
        addElement(element, duration)
    }

    fun addText(text: String, x: Float, y: Float, color: Int, size: Float, duration: Long, background: Int) {
        val element = OverlayElement("text", x, y, text = text, color = color, textSize = size, backgroundColor = background, duration = duration)
        addElement(element, duration)
    }

    fun addArrow(x1: Float, y1: Float, x2: Float, y2: Float, color: Int, strokeWidth: Float, headSize: Float, duration: Long) {
        val element = OverlayElement("arrow", x1, y1, x2, y2, color = color, strokeWidth = strokeWidth, headSize = headSize, duration = duration)
        addElement(element, duration)
    }

    fun addRect(left: Float, top: Float, right: Float, bottom: Float, color: Int, strokeWidth: Float, filled: Boolean, duration: Long) {
        val element = OverlayElement("rect", left, top, right, bottom, color = color, strokeWidth = strokeWidth, filled = filled, duration = duration)
        addElement(element, duration)
    }

    fun addHighlight(left: Float, top: Float, right: Float, bottom: Float, color: Int, strokeWidth: Float, cornerRadius: Float, duration: Long) {
        val element = OverlayElement("highlight", left, top, right, bottom, color = color, strokeWidth = strokeWidth, cornerRadius = cornerRadius, duration = duration)
        addElement(element, duration)
    }

    fun addLine(x1: Float, y1: Float, x2: Float, y2: Float, color: Int, strokeWidth: Float, duration: Long) {
        val element = OverlayElement("line", x1, y1, x2, y2, color = color, strokeWidth = strokeWidth, duration = duration)
        addElement(element, duration)
    }

    fun addPoint(x: Float, y: Float, radius: Float, color: Int, duration: Long) {
        val element = OverlayElement("point", x, y, radius = radius, color = color, filled = true, duration = duration)
        addElement(element, duration)
    }

    private fun addElement(element: OverlayElement, duration: Long) {
        elements.add(element)
        if (duration > 0) {
            handler.postDelayed({ removeElement(element) }, duration)
        }
        invalidate()
    }

    private fun removeElement(element: OverlayElement) {
        elements.remove(element)
        invalidate()
    }

    fun clear() {
        elements.clear()
        invalidate()
    }

    fun animatePulse(x: Float, y: Float, color: Int, maxRadius: Float, duration: Long, repeat: Int) {
        val element = OverlayElement("pulse", x, y, color = color, radius = maxRadius, duration = duration)
        element.isAnimating = true
        elements.add(element)

        val anim = object : Animation() {
            override fun applyTransformation(interpolatedTime: Float, t: Transformation) {
                element.animationProgress = interpolatedTime
                invalidate()
            }
        }.apply {
            duration = duration
            repeatCount = repeat - 1
            interpolator = AccelerateDecelerateInterpolator()
        }

        element.animation = anim
        startAnimation(anim)
    }

    fun animateRipple(x: Float, y: Float, color: Int, maxRadius: Float, duration: Long, repeat: Int) {
        animatePulse(x, y, color, maxRadius, duration, repeat)
    }

    fun fadeOutAll(duration: Long) {
        postDelayed({ clear() }, duration)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        for (element in elements) {
            drawElement(canvas, element)
        }
    }

    private fun drawElement(canvas: Canvas, element: OverlayElement) {
        paint.color = element.color
        paint.strokeWidth = element.strokeWidth
        paint.style = if (element.filled) Style.FILL else Style.STROKE

        when (element.type) {
            "circle" -> {
                val radius = if (element.isAnimating) element.radius * element.animationProgress else element.radius
                canvas.drawCircle(element.x, element.y, radius, paint)
            }
            "point" -> {
                canvas.drawCircle(element.x, element.y, element.radius, paint)
            }
            "text" -> {
                if (element.backgroundColor != 0) {
                    textPaint.color = element.backgroundColor
                    textPaint.style = Style.FILL
                    val bounds = Rect()
                    textPaint.getTextBounds(element.text, 0, element.text.length, bounds)
                    canvas.drawRect(
                        element.x - bounds.width()/2f - 8,
                        element.y - bounds.height() - 8,
                        element.x + bounds.width()/2f + 8,
                        element.y + 8,
                        textPaint
                    )
                }
                textPaint.color = element.color
                textPaint.textSize = element.textSize
                textPaint.style = Style.FILL
                canvas.drawText(element.text, element.x, element.y, textPaint)
            }
            "arrow" -> {
                canvas.drawLine(element.x, element.y, element.x2, element.y2, paint)
                val angle = Math.atan2(element.y2 - element.y, element.x2 - element.x).toFloat()
                val headSize = element.headSize
                val x3 = element.x2 - headSize * Math.cos(angle - Math.PI / 6).toFloat()
                val y3 = element.y2 - headSize * Math.sin(angle - Math.PI / 6).toFloat()
                val x4 = element.x2 - headSize * Math.cos(angle + Math.PI / 6).toFloat()
                val y4 = element.y2 - headSize * Math.sin(angle + Math.PI / 6).toFloat()
                canvas.drawLine(element.x2, element.y2, x3, y3, paint)
                canvas.drawLine(element.x2, element.y2, x4, y4, paint)
            }
            "rect" -> {
                canvas.drawRect(element.x, element.y, element.x2, element.y2, paint)
            }
            "highlight" -> {
                paint.style = Style.STROKE
                canvas.drawRoundRect(
                    RectF(element.x, element.y, element.x2, element.y2),
                    element.cornerRadius, element.cornerRadius, paint
                )
                fillPaint.color = element.color
                fillPaint.style = Style.FILL
                canvas.drawRoundRect(
                    RectF(element.x, element.y, element.x2, element.y2),
                    element.cornerRadius, element.cornerRadius, fillPaint
                )
            }
            "line" -> {
                canvas.drawLine(element.x, element.y, element.x2, element.y2, paint)
            }
            "pulse" -> {
                val radius = element.radius * element.animationProgress
                val alpha = (255 * (1 - element.animationProgress)).toInt()
                paint.color = (element.color and 0x00FFFFFF) or (alpha shl 24)
                canvas.drawCircle(element.x, element.y, radius, paint)
            }
        }
    }
}
