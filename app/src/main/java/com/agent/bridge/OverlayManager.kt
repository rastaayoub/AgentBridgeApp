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

    private val layoutParams: WindowManager.LayoutParams = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.MATCH_PARENT,
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_SYSTEM_ALERT,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT
    ).apply { gravity = Gravity.TOP or Gravity.START }

    init { windowManager.defaultDisplay.getRealMetrics(displayMetrics); createOverlayView() }
    private fun createOverlayView() { overlayView = OverlayView(service, displayMetrics) }

    fun show() { if (!isVisible && overlayView != null) { try { windowManager.addView(overlayView, layoutParams); isVisible = true } catch (e: Exception) { Timber.e(e, "Failed to show overlay") } } }
    fun hide() { if (isVisible && overlayView != null) { try { windowManager.removeView(overlayView); isVisible = false } catch (e: Exception) { Timber.e(e, "Failed to hide overlay") } } }
    fun clear() { overlayView?.clear() }
    fun draw(type: String, data: JsonObject) { handler.post { overlayView?.draw(type, data) } }
    fun animate(type: String, data: JsonObject) { handler.post { overlayView?.animate(type, data) } }
    
    fun isOverlayPermissionGranted(): Boolean = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) android.provider.Settings.canDrawOverlays(service) else true
    fun requestOverlayPermission(activity: android.app.Activity, requestCode: Int) { if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M && !android.provider.Settings.canDrawOverlays(service)) { val intent = android.content.Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION).apply { data = android.net.Uri.parse("package:${service.packageName}") }; activity.startActivityForResult(intent, requestCode) } }
}

class OverlayView(context: Context, displayMetrics: DisplayMetrics) : View(context) {
    private val elements: MutableList<OverlayElement> = mutableListOf()
    private val paint = Paint().apply { isAntiAlias = true; style = Style.STROKE; strokeWidth = 4f }
    private val textPaint = Paint().apply { isAntiAlias = true; textSize = 24f }
    private val fillPaint = Paint().apply { isAntiAlias = true; style = Style.FILL }
    private val handler = Handler(Looper.getMainLooper())

    inner class OverlayElement(
        val type: String, 
        val x: Float, 
        val y: Float, 
        val x2: Float = 0.0f, 
        val y2: Float = 0.0f, 
        val radius: Float = 0.0f, 
        val color: Int = 0xFFFF0000.toInt(), 
        val strokeWidth: Float = 4.0f, 
        val filled: Boolean = false, 
        val text: String = "", 
        val textSize: Float = 24.0f, 
        val backgroundColor: Int = 0, 
        val duration: Int = 0, 
        val headSize: Float = 20.0f, 
        val cornerRadius: Float = 8.0f
    ) {
        var animationProgress: Float = 0.0f
        var animation: Animation? = null
        var isAnimating = false
    }

    fun draw(type: String, data: JsonObject) {
        when (type) {
            "circle" -> { 
                val x: Float = data.get("x")?.asFloat ?: 0.0f
                val y: Float = data.get("y")?.asFloat ?: 0.0f
                val radius: Float = data.get("radius")?.asFloat ?: 50.0f
                val color: Int = data.get("color")?.asInt ?: 0xFFFF0000.toInt()
                val strokeWidth: Float = data.get("stroke_width")?.asFloat ?: 4.0f
                val filled: Boolean = data.get("filled")?.asBoolean ?: false
                val duration: Int = data.get("duration")?.asInt ?: 0
                elements.add(OverlayElement("circle", x, y, 0.0f, 0.0f, radius, color, strokeWidth, filled, duration = duration))
                if (duration > 0) handler.postDelayed({ elements.remove(elements.last()) }, duration.toLong())
                invalidate() 
            }
            "text" -> { 
                val textStr: String = data.get("text")?.asString ?: ""
                val x: Float = data.get("x")?.asFloat ?: 0.0f
                val y: Float = data.get("y")?.asFloat ?: 0.0f
                val color: Int = data.get("color")?.asInt ?: 0xFFFFFFFF.toInt()
                val size: Float = data.get("size")?.asFloat ?: 24.0f
                val duration: Int = data.get("duration")?.asInt ?: 0
                val background: Int = data.get("background")?.asInt ?: 0x00000000.toInt()
                elements.add(OverlayElement("text", x, y, text = textStr, color = color, textSize = size, backgroundColor = background, duration = duration))
                if (duration > 0) handler.postDelayed({ elements.remove(elements.last()) }, duration.toLong())
                invalidate() 
            }
        }
    }

    fun animate(type: String, data: JsonObject) {}
    fun clear() { elements.clear(); invalidate() }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        for (element in elements) {
            paint.color = element.color
            paint.strokeWidth = element.strokeWidth
            paint.style = if (element.filled) Style.FILL else Style.STROKE
            when (element.type) {
                "circle" -> canvas.drawCircle(element.x, element.y, element.radius, paint)
                "text" -> { 
                    textPaint.color = element.color
                    textPaint.textSize = element.textSize
                    textPaint.style = Style.FILL
                    canvas.drawText(element.text, element.x, element.y, textPaint) 
                }
            }
        }
    }
}
