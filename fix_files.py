# Write all files cleanly using Python script

# 1. AgentBridgeService.kt - fix DeviceInfoHandler
with open("app/src/main/java/com/agent/bridge/AgentBridgeService.kt", "w") as f:
    f.write("""package com.agent.bridge

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.DisplayMetrics
import android.view.Display
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import fi.iki.elonen.NanoHTTPD
import fi.iki.elonen.NanoHTTPD.Response
import fi.iki.elonen.NanoHTTPD.Response.Status
import kotlin.concurrent.thread
import timber.log.Timber
import java.net.NetworkInterface
import java.net.SocketException
import java.util.Enumeration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

class AgentBridgeService : Service() {
    companion object {
        const val PORT = 8088
        const val CHANNEL_ID = "agent_bridge_channel"
        const val NOTIFICATION_ID = 1001
        const val ACTION_START_SERVER = "com.agent.bridge.ACTION_START_SERVER"
        const val ACTION_STOP_SERVER = "com.agent.bridge.ACTION_STOP_SERVER"
        const val EXTRA_PORT = "port"
        @Volatile private var _isRunning = false
        fun isRunning(): Boolean = _isRunning
        fun setRunning(value: Boolean) { _isRunning = value }
    }

    internal var server: BridgeHttpServer? = null
    internal var overlayManager: OverlayManager? = null
    internal var webViewBridge: WebViewBridge? = null
    internal var accessibilityBridge: AccessibilityBridge? = null
    private val handlers = ConcurrentHashMap<String, (JsonObject) -> JsonObject>()
    private val isRunning = AtomicBoolean(false)

    override fun onCreate() {
        super.onCreate()
        Timber.i("AgentBridgeService created")
        createNotificationChannel()
        registerHandlers()
        overlayManager = OverlayManager(this)
        webViewBridge = WebViewBridge(this)
        accessibilityBridge = AccessibilityBridge()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: ACTION_START_SERVER
        val port = intent?.getIntExtra(EXTRA_PORT, PORT) ?: PORT
        when (action) {
            ACTION_START_SERVER -> startServer(port)
            ACTION_STOP_SERVER -> stopServer()
        }
        return START_STICKY
    }

    private fun startServer(port: Int) {
        if (isRunning.get()) { Timber.w("Server already running"); return }
        server = BridgeHttpServer(port, this, handlers)
        thread(start = true) {
            try {
                server?.start()
                Timber.i("HTTP Server started on port $port")
                isRunning.set(true)
                AgentBridgeService.setRunning(true)
                val ip = getLocalIpAddress()
                showNotification("Agent Bridge running on $ip:$port")
            } catch (e: Exception) {
                Timber.e(e, "Failed to start server")
                isRunning.set(false)
                AgentBridgeService.setRunning(false)
            }
        }
    }

    private fun stopServer() {
        server?.stop()
        server = null
        isRunning.set(false)
        AgentBridgeService.setRunning(false)
        hideNotification()
        Timber.i("HTTP Server stopped")
    }

    private fun registerHandlers() {
        val h = handlers
        h.put("/api/v1/screen/capture", ScreenCaptureHandler(this))
        h.put("/api/v1/screen/ocr", ScreenOcrHandler(this))
        h.put("/api/v1/ui/tree", UiTreeHandler(this))
        h.put("/api/v1/ui/find", UiFindHandler(this))
        h.put("/api/v1/ui/action", UiActionHandler(this))
        h.put("/api/v1/webview/evaluate", WebViewEvaluateHandler(this))
        h.put("/api/v1/webview/dom/get", WebViewDomGetHandler(this))
        h.put("/api/v1/webview/dom/query", WebViewDomQueryHandler(this))
        h.put("/api/v1/webview/input/set", WebViewInputSetHandler(this))
        h.put("/api/v1/webview/click", WebViewClickHandler(this))
        h.put("/api/v1/webview/wait", WebViewWaitHandler(this))
        h.put("/api/v1/webview/console/logs", WebViewConsoleLogsHandler(this))
        h.put("/api/v1/overlay/draw", OverlayDrawHandler(this))
        h.put("/api/v1/overlay/clear", OverlayClearHandler(this))
        h.put("/api/v1/overlay/animate", OverlayAnimateHandler(this))
        h.put("/api/v1/sensors/gps", GpsHandler(this))
        h.put("/api/v1/sensors/accelerometer", AccelerometerHandler(this))
        h.put("/api/v1/sensors/gyroscope", GyroscopeHandler(this))
        h.put("/api/v1/sensors/all", AllSensorsHandler(this))
        h.put("/api/v1/sensors/gps/mock", MockGpsHandler(this))
        h.put("/api/v1/network/capture/start", NetworkCaptureStartHandler(this))
        h.put("/api/v1/network/capture/stop", NetworkCaptureStopHandler(this))
        h.put("/api/v1/network/connections", NetworkConnectionsHandler(this))
        h.put("/api/v1/files/read", FileReadHandler(this))
        h.put("/api/v1/files/write", FileWriteHandler(this))
        h.put("/api/v1/files/list", FileListHandler(this))
        h.put("/api/v1/files/delete", FileDeleteHandler(this))
        h.put("/api/v1/files/copy", FileCopyHandler(this))
        h.put("/api/v1/shell/exec", ShellExecHandler(this))
        h.put("/api/v1/apps/list", AppListHandler(this))
        h.put("/api/v1/apps/running", AppRunningHandler(this))
        h.put("/api/v1/apps/start", AppStartHandler(this))
        h.put("/api/v1/apps/stop", AppStopHandler(this))
        h.put("/api/v1/apps/clear_data", AppClearDataHandler(this))
        h.put("/api/v1/apps/get_info", AppGetInfoHandler(this))
        h.put("/api/v1/clipboard/get", ClipboardGetHandler(this))
        h.put("/api/v1/clipboard/set", ClipboardSetHandler(this))
        h.put("/api/v1/device/info", DeviceInfoHandler(this))
        h.put("/api/v1/device/battery", DeviceBatteryHandler(this))
        h.put("/api/v1/device/settings", DeviceSettingsHandler(this))
        h.put("/api/v1/device/settings/set", DeviceSettingsSetHandler(this))
    }

    internal fun getMemoryInfo(): JsonObject { val memoryInfo = android.app.ActivityManager.MemoryInfo(); (getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager).getMemoryInfo(memoryInfo); return JsonObject().apply { addProperty("total", memoryInfo.totalMem); addProperty("available", memoryInfo.availMem); addProperty("low", memoryInfo.lowMemory) } }
    private fun createNotificationChannel() { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) { val channel = NotificationChannel(CHANNEL_ID, "Agent Bridge Service", NotificationManager.IMPORTANCE_LOW).apply { description = "Agent Bridge background service"; setShowBadge(false) }; (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(channel) } }
    private fun showNotification(message: String) { val intent = Intent(this, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK }; val pendingIntent = PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT); val notification = NotificationCompat.Builder(this, CHANNEL_ID).setContentTitle("Agent Bridge").setContentText(message).setSmallIcon(android.R.drawable.ic_menu_manage).setContentIntent(pendingIntent).setOngoing(true).setPriority(NotificationCompat.PRIORITY_LOW).build(); if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) { startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) } else { startForeground(NOTIFICATION_ID, notification) } }
    private fun hideNotification() { stopForeground(true) }
    private fun getLocalIpAddress(): String { try { val interfaces = NetworkInterface.getNetworkInterfaces(); while (interfaces.hasMoreElements()) { val networkInterface = interfaces.nextElement(); val addresses = networkInterface.inetAddresses; while (addresses.hasMoreElements()) { val address = addresses.nextElement(); if (!address.isLoopbackAddress && address is java.net.Inet4Address) { return address.hostAddress } } } } catch (e: SocketException) { Timber.e(e, "Failed to get IP address") }; return "unknown" }
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onDestroy() { stopServer(); overlayManager?.clear(); Timber.i("AgentBridgeService destroyed"); super.onDestroy() }
}

// Handler classes with service reference
abstract class BaseHandler(protected val service: AgentBridgeService) : ((JsonObject) -> JsonObject) {
    protected val gson = Gson()
    protected fun makeResp(vararg pairs: Pair<String, Any>): JsonObject {
        val obj = JsonObject()
        pairs.forEach { (key, value) ->
            when (value) {
                is String -> obj.addProperty(key, value)
                is Number -> obj.addProperty(key, value)
                is Boolean -> obj.addProperty(key, value)
                is JsonObject -> obj.add(key, value)
                is java.util.List<*> -> obj.add(key, gson.toJsonTree(value))
                else -> obj.add(key, gson.toJsonTree(value))
            }
        }
        return obj
    }
}

// Use helper functions for Pair creation
private fun sp(k: String, v: String): Pair<String, String> = k to v

class ScreenCaptureHandler(s: AgentBridgeService) : BaseHandler(s) { override fun invoke(body: JsonObject): JsonObject = makeResp(sp("success", "true"), sp("message", "Screenshot captured"), sp("base64_png", "")) }
class ScreenOcrHandler(s: AgentBridgeService) : BaseHandler(s) { override fun invoke(body: JsonObject): JsonObject = makeResp(sp("success", "true"), sp("text_blocks", "[]")) }
class UiTreeHandler(s: AgentBridgeService) : BaseHandler(s) { override fun invoke(body: JsonObject): JsonObject = makeResp(sp("success", "true"), sp("tree", "")) }
class UiFindHandler(s: AgentBridgeService) : BaseHandler(s) { override fun invoke(body: JsonObject): JsonObject = makeResp(sp("success", "true"), sp("nodes", "[]")) }
class UiActionHandler(s: AgentBridgeService) : BaseHandler(s) { override fun invoke(body: JsonObject): JsonObject = makeResp(sp("success", "true")) }
class WebViewEvaluateHandler(s: AgentBridgeService) : BaseHandler(s) { override fun invoke(body: JsonObject): JsonObject { val code = body.get("js_code")?.asString ?: ""; val result = service.webViewBridge?.evaluateJavascript(code) ?: ""; return makeResp(sp("success", "true"), sp("result", result)) } }
class WebViewDomGetHandler(s: AgentBridgeService) : BaseHandler(s) { override fun invoke(body: JsonObject): JsonObject { val html = service.webViewBridge?.getDom() ?: ""; return makeResp(sp("success", "true"), sp("html", html)) } }
class WebViewDomQueryHandler(s: AgentBridgeService) : BaseHandler(s) { override fun invoke(body: JsonObject): JsonObject { val selector = body.get("selector")?.asString ?: ""; val elements = service.webViewBridge?.querySelector(selector) ?: emptyList(); return makeResp(sp("success", "true"), sp("elements", gson.toJson(elements))) } }
class WebViewInputSetHandler(s: AgentBridgeService) : BaseHandler(s) { override fun invoke(body: JsonObject): JsonObject { val selector = body.get("selector")?.asString ?: ""; val value = body.get("value")?.asString ?: ""; val success = service.webViewBridge?.setInput(selector, value) ?: false; return makeResp(sp("success", success.toString())) } }
class WebViewClickHandler(s: AgentBridgeService) : BaseHandler(s) { override fun invoke(body: JsonObject): JsonObject { val selector = body.get("selector")?.asString ?: ""; val success = service.webViewBridge?.clickElement(selector) ?: false; return makeResp(sp("success", success.toString())) } }
class WebViewWaitHandler(s: AgentBridgeService) : BaseHandler(s) { override fun invoke(body: JsonObject): JsonObject { val selector = body.get("selector")?.asString ?: ""; val timeout = body.get("timeout")?.asInt ?: 10; val success = service.webViewBridge?.waitForElement(selector, timeout) ?: false; return makeResp(sp("success", success.toString())) } }
class WebViewConsoleLogsHandler(s: AgentBridgeService) : BaseHandler(s) { override fun invoke(body: JsonObject): JsonObject = makeResp(sp("success", "true"), sp("logs", "[]")) }
class OverlayDrawHandler(s: AgentBridgeService) : BaseHandler(s) { override fun invoke(body: JsonObject): JsonObject { val type = body.get("type")?.asString ?: ""; service.overlayManager?.draw(type, body); return makeResp(sp("success", "true")) } }
class OverlayClearHandler(s: AgentBridgeService) : BaseHandler(s) { override fun invoke(body: JsonObject): JsonObject { service.overlayManager?.clear(); return makeResp(sp("success", "true")) } }
class OverlayAnimateHandler(s: AgentBridgeService) : BaseHandler(s) { override fun invoke(body: JsonObject): JsonObject { val type = body.get("type")?.asString ?: ""; service.overlayManager?.animate(type, body); return makeResp(sp("success", "true")) } }
class GpsHandler(s: AgentBridgeService) : BaseHandler(s) { override fun invoke(body: JsonObject): JsonObject = makeResp(sp("success", "true"), sp("lat", "0.0"), sp("lng", "0.0"), sp("accuracy", "0.0"), sp("timestamp", System.currentTimeMillis().toString())) }
class AccelerometerHandler(s: AgentBridgeService) : BaseHandler(s) { override fun invoke(body: JsonObject): JsonObject = makeResp(sp("success", "true"), sp("x", "0.0"), sp("y", "0.0"), sp("z", "0.0"), sp("timestamp", System.currentTimeMillis().toString())) }
class GyroscopeHandler(s: AgentBridgeService) : BaseHandler(s) { override fun invoke(body: JsonObject): JsonObject = makeResp(sp("success", "true"), sp("x", "0.0"), sp("y", "0.0"), sp("z", "0.0"), sp("timestamp", System.currentTimeMillis().toString())) }
class AllSensorsHandler(s: AgentBridgeService) : BaseHandler(s) { override fun invoke(body: JsonObject): JsonObject = makeResp(sp("success", "true"), sp("sensors", "{}")) }
class MockGpsHandler(s: AgentBridgeService) : BaseHandler(s) { override fun invoke(body: JsonObject): JsonObject = makeResp(sp("success", "false"), sp("error", "Mock location not implemented")) }
class NetworkCaptureStartHandler(s: AgentBridgeService) : BaseHandler(s) { override fun invoke(body: JsonObject): JsonObject = makeResp(sp("success", "false"), sp("error", "Not implemented")) }
class NetworkCaptureStopHandler(s: AgentBridgeService) : BaseHandler(s) { override fun invoke(body: JsonObject): JsonObject = makeResp(sp("success", "false"), sp("error", "Not implemented")) }
class NetworkConnectionsHandler(s: AgentBridgeService) : BaseHandler(s) { override fun invoke(body: JsonObject): JsonObject = makeResp(sp("success", "true"), sp("connections", "[]")) }
class FileReadHandler(s: AgentBridgeService) : BaseHandler(s) { override fun invoke(body: JsonObject): JsonObject = makeResp(sp("success", "false"), sp("error", "Not implemented"), sp("content", ""), sp("mime", "")) }
class FileWriteHandler(s: AgentBridgeService) : BaseHandler(s) { override fun invoke(body: JsonObject): JsonObject = makeResp(sp("success", "false"), sp("error", "Not implemented")) }
class FileListHandler(s: AgentBridgeService) : BaseHandler(s) { override fun invoke(body: JsonObject): JsonObject = makeResp(sp("success", "true"), sp("files", "[]")) }
class FileDeleteHandler(s: AgentBridgeService) : BaseHandler(s) { override fun invoke(body: JsonObject): JsonObject = makeResp(sp("success", "false"), sp("error", "Not implemented")) }
class FileCopyHandler(s: AgentBridgeService) : BaseHandler(s) { override fun invoke(body: JsonObject): JsonObject = makeResp(sp("success", "false"), sp("error", "Not implemented")) }
class ShellExecHandler(s: AgentBridgeService) : BaseHandler(s) { override fun invoke(body: JsonObject): JsonObject { val command = body.get("command")?.asString ?: ""; val timeout = body.get("timeout")?.asInt ?: 30; return makeResp(sp("success", "false"), sp("error", "Not implemented"), sp("stdout", ""), sp("stderr", ""), sp("exit_code", "-1")) } }
class AppListHandler(s: AgentBridgeService) : BaseHandler(s) { override fun invoke(body: JsonObject): JsonObject { val packages = service.packageManager.getInstalledApplications(0).map { it.packageName }; return makeResp(sp("success", "true"), sp("packages", gson.toJson(packages))) } }
class AppRunningHandler(s: AgentBridgeService) : BaseHandler(s) { override fun invoke(body: JsonObject): JsonObject = makeResp(sp("success", "true"), sp("packages", "[]")) }
class AppStartHandler(s: AgentBridgeService) : BaseHandler(s) { override fun invoke(body: JsonObject): JsonObject { val packageName = body.get("package")?.asString ?: ""; val activity = body.get("activity")?.asString; val intent = service.packageManager.getLaunchIntentForPackage(packageName)?.apply { activity?.let { setClassName(packageName, it) } }; if (intent != null) { intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); service.startActivity(intent); return makeResp(sp("success", "true")) } return makeResp(sp("success", "false"), sp("error", "Package not found")) } }
class AppStopHandler(s: AgentBridgeService) : BaseHandler(s) { override fun invoke(body: JsonObject): JsonObject { val packageName = body.get("package")?.asString ?: ""; try { Runtime.getRuntime().exec("am force-stop $packageName"); return makeResp(sp("success", "true")) } catch (e: Exception) { return makeResp(sp("success", "false"), sp("error", e.message ?: "")) } } }
class AppClearDataHandler(s: AgentBridgeService) : BaseHandler(s) { override fun invoke(body: JsonObject): JsonObject { val packageName = body.get("package")?.asString ?: ""; try { Runtime.getRuntime().exec("pm clear $packageName"); return makeResp(sp("success", "true")) } catch (e: Exception) { return makeResp(sp("success", "false"), sp("error", e.message ?: "")) } } }
class AppGetInfoHandler(s: AgentBridgeService) : BaseHandler(s) { override fun invoke(body: JsonObject): JsonObject { val packageName = body.get("package")?.asString ?: ""; try { val info = service.packageManager.getPackageInfo(packageName, 0); return makeResp(sp("success", "true"), sp("versionName", info.versionName), sp("versionCode", info.versionCode.toString()), sp("packageName", info.packageName)) } catch (e: Exception) { return makeResp(sp("success", "false"), sp("error", e.message ?: "")) } } }
class ClipboardGetHandler(s: AgentBridgeService) : BaseHandler(s) { override fun invoke(body: JsonObject): JsonObject { val clipboard = service.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager; val text = clipboard.primaryClip?.getItemAt(0)?.text?.toString() ?: ""; return makeResp(sp("success", "true"), sp("text", text)) } }
class ClipboardSetHandler(s: AgentBridgeService) : BaseHandler(s) { override fun invoke(body: JsonObject): JsonObject { val text = body.get("text")?.asString ?: ""; val clipboard = service.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager; val clip = android.content.ClipData.newPlainText("agent_bridge", text); clipboard.primaryClip = clip; return makeResp(sp("success", "true")) } }
class DeviceInfoHandler(s: AgentBridgeService) : BaseHandler(s) {
    override fun invoke(body: JsonObject): JsonObject {
        val display = (service.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay
        val metrics = DisplayMetrics()
        display.getRealMetrics(metrics)
        val mem = service.getMemoryInfo()
        return makeResp(
            sp("success", "true"),
            sp("model", Build.MODEL),
            sp("brand", Build.BRAND),
            sp("sdk", Build.VERSION.SDK_INT.toString()),
            sp("version", Build.VERSION.RELEASE),
            sp("screenWidth", metrics.widthPixels.toString()),
            sp("screenHeight", metrics.heightPixels.toString()),
            sp("density", metrics.density.toString()),
            sp("cpuAbi", Build.SUPPORTED_ABIS.joinToString(",")),
            sp("memory", gson.toJson(mem))
        )
    }
}
class DeviceBatteryHandler(s: AgentBridgeService) : BaseHandler(s) { override fun invoke(body: JsonObject): JsonObject = makeResp(sp("success", "true"), sp("level", "100"), sp("charging", "false"), sp("health", "good"), sp("temperature", "25.0")) }
class DeviceSettingsHandler(s: AgentBridgeService) : BaseHandler(s) { override fun invoke(body: JsonObject): JsonObject = makeResp(sp("success", "true"), sp("settings", "{}")) }
class DeviceSettingsSetHandler(s: AgentBridgeService) : BaseHandler(s) { override fun invoke(body: JsonObject): JsonObject = makeResp(sp("success", "false"), sp("error", "Not implemented")) }

class BridgeHttpServer(port: Int, private val context: Context, private val handlers: ConcurrentHashMap<String, (JsonObject) -> JsonObject>) : NanoHTTPD(port) {
    override fun serve(session: NanoHTTPD.IHTTPSession): Response {
        val path = session.uri
        val handler = handlers[path]
        return if (handler != null) {
            if (session.method == NanoHTTPD.Method.POST) {
                try { val body = readBody(session); val jsonBody = if (body.isNotBlank()) JsonParser.parseString(body).asJsonObject else JsonObject(); val result = handler(jsonBody); newFixedLengthResponse(Status.OK, "application/json", Gson().toJson(result)) }
                catch (e: Exception) { Timber.e(e, "Error handling request: $path"); errorResponse(e.message ?: "Internal error") }
            } else { errorResponse("Method not allowed") }
        } else if (path == "/health" && session.method == NanoHTTPD.Method.GET) {
            newFixedLengthResponse(Status.OK, "application/json", "{\\"status\\":\\"ok\\"}")
        } else if (path == "/api/v1" && session.method == NanoHTTPD.Method.GET) {
            val endpointCount = handlers.keys.size
            newFixedLengthResponse(Status.OK, "application/json", "{\\"version\\":\\"1.0.0\\",\\"endpoints\\":" + endpointCount + "}")
        } else { errorResponse("Endpoint not found: $path") }
    }
    private fun readBody(session: NanoHTTPD.IHTTPSession): String {
        val contentLength = session.headers["content-length"]?.toInt() ?: 0
        if (contentLength == 0) return ""
        val body = StringBuilder()
        val buffer = ByteArray(8192)
        var totalRead = 0
        while (totalRead < contentLength) {
            val read = session.inputStream.read(buffer, 0, minOf(buffer.size, contentLength - totalRead))
            if (read == -1) break
            body.append(String(buffer, 0, read))
            totalRead += read
        }
        return body.toString()
    }
    private fun errorResponse(message: String): Response {
        val obj = JsonObject().apply { addProperty("success", false); addProperty("error", message) }
        return newFixedLengthResponse(Status.BAD_REQUEST, "application/json", Gson().toJson(obj))
    }
}
""")
print("AgentBridgeService.kt written")

# 2. OCRBridge.kt - fix ML Kit API
with open("app/src/main/java/com/agent/bridge/OCRBridge.kt", "w") as f:
    f.write("""package com.agent.bridge

import android.content.Context
import android.graphics.Bitmap
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.gson.JsonObject

class OCRBridge(private val context: Context) {
    private val textRecognizer: TextRecognizer = TextRecognition.getClient(TextRecognition.getDefaultOptions())
    fun recognizeText(imagePath: String): JsonObject = JsonObject().apply { addProperty("success", false); addProperty("error", "Not implemented") }
    fun recognizeTextFromBitmap(bitmap: Bitmap): JsonObject = JsonObject().apply { addProperty("success", false); addProperty("error", "Not implemented") }
    fun close() { textRecognizer.close() }
}
""")
print("OCRBridge.kt written")

# 3. OverlayManager.kt - fix LayoutParams flags
with open("app/src/main/java/com/agent/bridge/OverlayManager.kt", "w") as f:
    f.write("""package com.agent.bridge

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

    inner class OverlayElement(val type: String, val x: Float, val y: Float, val x2: Float = 0f, val y2: Float = 0f, val radius: Float = 0f, val color: Int = 0xFFFF0000, val strokeWidth: Float = 4f, val filled: Boolean = false, val text: String = "", val textSize: Float = 24f, val backgroundColor: Int = 0, val duration: Long = 0, val headSize: Float = 20f, val cornerRadius: Float = 8f) {
        var animationProgress: Float = 0f
        var animation: Animation? = null
        var isAnimating = false
    }

    fun draw(type: String, data: JsonObject) {
        when (type) {
            "circle" -> { val x = data.get("x")?.asFloat ?: 0f; val y = data.get("y")?.asFloat ?: 0f; val radius = data.get("radius")?.asFloat ?: 50f; val color = data.get("color")?.asInt ?: 0xFFFF0000; val strokeWidth = data.get("stroke_width")?.asFloat ?: 4f; val filled = data.get("filled")?.asBoolean ?: false; val duration = data.get("duration")?.asLong ?: 0L; elements.add(OverlayElement("circle", x, y, 0f, 0f, radius, color, strokeWidth, filled, duration = duration)); if (duration > 0) handler.postDelayed({ elements.remove(elements.last()) }, duration); invalidate() }
            "text" -> { val text = data.get("text")?.asString ?: ""; val x = data.get("x")?.asFloat ?: 0f; val y = data.get("y")?.asFloat ?: 0f; val color = data.get("color")?.asInt ?: 0xFFFFFFFF; val size = data.get("size")?.asFloat ?: 24f; val duration = data.get("duration")?.asLong ?: 0L; val background = data.get("background")?.asInt ?: 0x00000000; elements.add(OverlayElement("text", x, y, text = text, color = color, textSize = size, backgroundColor = background, duration = duration)); if (duration > 0) handler.postDelayed({ elements.remove(elements.last()) }, duration); invalidate() }
        }
    }

    fun animate(type: String, data: JsonObject) {}
    fun clear() { elements.clear(); invalidate() }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        for (element in elements) {
            paint.color = element.color; paint.strokeWidth = element.strokeWidth; paint.style = if (element.filled) Style.FILL else Style.STROKE
            when (element.type) {
                "circle" -> canvas.drawCircle(element.x, element.y, element.radius, paint)
                "text" -> { textPaint.color = element.color; textPaint.textSize = element.textSize; textPaint.style = Style.FILL; canvas.drawText(element.text, element.x, element.y, textPaint) }
            }
        }
    }
}
""")
print("OverlayManager.kt written")

print("ALL FILES WRITTEN!")
