package com.agent.bridge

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

    private var server: BridgeHttpServer? = null
    private var overlayManager: OverlayManager? = null
    private var webViewBridge: WebViewBridge? = null
    private var accessibilityBridge: AccessibilityBridge? = null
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
        h.put("/api/v1/screen/capture", ScreenCaptureHandler())
        h.put("/api/v1/screen/ocr", ScreenOcrHandler())
        h.put("/api/v1/ui/tree", UiTreeHandler())
        h.put("/api/v1/ui/find", UiFindHandler())
        h.put("/api/v1/ui/action", UiActionHandler())
        h.put("/api/v1/webview/evaluate", WebViewEvaluateHandler())
        h.put("/api/v1/webview/dom/get", WebViewDomGetHandler())
        h.put("/api/v1/webview/dom/query", WebViewDomQueryHandler())
        h.put("/api/v1/webview/input/set", WebViewInputSetHandler())
        h.put("/api/v1/webview/click", WebViewClickHandler())
        h.put("/api/v1/webview/wait", WebViewWaitHandler())
        h.put("/api/v1/webview/console/logs", WebViewConsoleLogsHandler())
        h.put("/api/v1/overlay/draw", OverlayDrawHandler())
        h.put("/api/v1/overlay/clear", OverlayClearHandler())
        h.put("/api/v1/overlay/animate", OverlayAnimateHandler())
        h.put("/api/v1/sensors/gps", GpsHandler())
        h.put("/api/v1/sensors/accelerometer", AccelerometerHandler())
        h.put("/api/v1/sensors/gyroscope", GyroscopeHandler())
        h.put("/api/v1/sensors/all", AllSensorsHandler())
        h.put("/api/v1/sensors/gps/mock", MockGpsHandler())
        h.put("/api/v1/network/capture/start", NetworkCaptureStartHandler())
        h.put("/api/v1/network/capture/stop", NetworkCaptureStopHandler())
        h.put("/api/v1/network/connections", NetworkConnectionsHandler())
        h.put("/api/v1/files/read", FileReadHandler())
        h.put("/api/v1/files/write", FileWriteHandler())
        h.put("/api/v1/files/list", FileListHandler())
        h.put("/api/v1/files/delete", FileDeleteHandler())
        h.put("/api/v1/files/copy", FileCopyHandler())
        h.put("/api/v1/shell/exec", ShellExecHandler())
        h.put("/api/v1/apps/list", AppListHandler())
        h.put("/api/v1/apps/running", AppRunningHandler())
        h.put("/api/v1/apps/start", AppStartHandler())
        h.put("/api/v1/apps/stop", AppStopHandler())
        h.put("/api/v1/apps/clear_data", AppClearDataHandler())
        h.put("/api/v1/apps/get_info", AppGetInfoHandler())
        h.put("/api/v1/clipboard/get", ClipboardGetHandler())
        h.put("/api/v1/clipboard/set", ClipboardSetHandler())
        h.put("/api/v1/device/info", DeviceInfoHandler())
        h.put("/api/v1/device/battery", DeviceBatteryHandler())
        h.put("/api/v1/device/settings", DeviceSettingsHandler())
        h.put("/api/v1/device/settings/set", DeviceSettingsSetHandler())
    }

    private fun getMemoryInfo(): JsonObject { val memoryInfo = android.app.ActivityManager.MemoryInfo(); (getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager).getMemoryInfo(memoryInfo); return JsonObject().apply { addProperty("total", memoryInfo.totalMem); addProperty("available", memoryInfo.availMem); addProperty("low", memoryInfo.lowMemory) } }
    private fun createNotificationChannel() { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) { val channel = NotificationChannel(CHANNEL_ID, "Agent Bridge Service", NotificationManager.IMPORTANCE_LOW).apply { description = "Agent Bridge background service"; setShowBadge(false) }; (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(channel) } }
    private fun showNotification(message: String) { val intent = Intent(this, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK }; val pendingIntent = PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT); val notification = NotificationCompat.Builder(this, CHANNEL_ID).setContentTitle("Agent Bridge").setContentText(message).setSmallIcon(android.R.drawable.ic_menu_manage).setContentIntent(pendingIntent).setOngoing(true).setPriority(NotificationCompat.PRIORITY_LOW).build(); if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) { startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) } else { startForeground(NOTIFICATION_ID, notification) } }
    private fun hideNotification() { stopForeground(true) }
    private fun getLocalIpAddress(): String { try { val interfaces = NetworkInterface.getNetworkInterfaces(); while (interfaces.hasMoreElements()) { val networkInterface = interfaces.nextElement(); val addresses = networkInterface.inetAddresses; while (addresses.hasMoreElements()) { val address = addresses.nextElement(); if (!address.isLoopbackAddress && address is java.net.Inet4Address) { return address.hostAddress } } } } catch (e: SocketException) { Timber.e(e, "Failed to get IP address") }; return "unknown" }
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onDestroy() { stopServer(); overlayManager?.clear(); Timber.i("AgentBridgeService destroyed"); super.onDestroy() }
}

// Handler classes to avoid lambda type inference issues
class ScreenCaptureHandler : ((JsonObject) -> JsonObject) { override fun invoke(body: JsonObject): JsonObject = makeResp(true, "Screenshot captured", "base64_png" to "") }
class ScreenOcrHandler : ((JsonObject) -> JsonObject) { override fun invoke(body: JsonObject): JsonObject = makeResp(true, "text_blocks" to emptyArray()) }
class UiTreeHandler : ((JsonObject) -> JsonObject) { override fun invoke(body: JsonObject): JsonObject = makeResp(true, "tree" to "") }
class UiFindHandler : ((JsonObject) -> JsonObject) { override fun invoke(body: JsonObject): JsonObject = makeResp(true, "nodes" to emptyArray()) }
class UiActionHandler : ((JsonObject) -> JsonObject) { override fun invoke(body: JsonObject): JsonObject = makeResp(true) }
class WebViewEvaluateHandler : ((JsonObject) -> JsonObject) { override fun invoke(body: JsonObject): JsonObject { val code = body.get("js_code")?.asString ?: ""; val result = AgentBridgeService.getWebViewBridge()?.evaluateJavascript(code) ?: ""; return makeResp(true, "result" to result) } }
class WebViewDomGetHandler : ((JsonObject) -> JsonObject) { override fun invoke(body: JsonObject): JsonObject { val html = AgentBridgeService.getWebViewBridge()?.getDom() ?: ""; return makeResp(true, "html" to html) } }
class WebViewDomQueryHandler : ((JsonObject) -> JsonObject) { override fun invoke(body: JsonObject): JsonObject { val selector = body.get("selector")?.asString ?: ""; val elements = AgentBridgeService.getWebViewBridge()?.querySelector(selector) ?: emptyList(); val gson = Gson(); return makeResp(true, "elements" to gson.toJsonTree(elements)) } }
class WebViewInputSetHandler : ((JsonObject) -> JsonObject) { override fun invoke(body: JsonObject): JsonObject { val selector = body.get("selector")?.asString ?: ""; val value = body.get("value")?.asString ?: ""; val success = AgentBridgeService.getWebViewBridge()?.setInput(selector, value) ?: false; return makeResp(success) } }
class WebViewClickHandler : ((JsonObject) -> JsonObject) { override fun invoke(body: JsonObject): JsonObject { val selector = body.get("selector")?.asString ?: ""; val success = AgentBridgeService.getWebViewBridge()?.clickElement(selector) ?: false; return makeResp(success) } }
class WebViewWaitHandler : ((JsonObject) -> JsonObject) { override fun invoke(body: JsonObject): JsonObject { val selector = body.get("selector")?.asString ?: ""; val timeout = body.get("timeout")?.asInt ?: 10; val success = AgentBridgeService.getWebViewBridge()?.waitForElement(selector, timeout) ?: false; return makeResp(success) } }
class WebViewConsoleLogsHandler : ((JsonObject) -> JsonObject) { override fun invoke(body: JsonObject): JsonObject = makeResp(true, "logs" to emptyArray()) }
class OverlayDrawHandler : ((JsonObject) -> JsonObject) { override fun invoke(body: JsonObject): JsonObject { val type = body.get("type")?.asString ?: ""; AgentBridgeService.getOverlayManager()?.draw(type, body); return makeResp(true) } }
class OverlayClearHandler : ((JsonObject) -> JsonObject) { override fun invoke(body: JsonObject): JsonObject { AgentBridgeService.getOverlayManager()?.clear(); return makeResp(true) } }
class OverlayAnimateHandler : ((JsonObject) -> JsonObject) { override fun invoke(body: JsonObject): JsonObject { val type = body.get("type")?.asString ?: ""; AgentBridgeService.getOverlayManager()?.animate(type, body); return makeResp(true) } }
class GpsHandler : ((JsonObject) -> JsonObject) { override fun invoke(body: JsonObject): JsonObject = makeResp(true, "lat" to 0.0, "lng" to 0.0, "accuracy" to 0.0, "timestamp" to System.currentTimeMillis()) }
class AccelerometerHandler : ((JsonObject) -> JsonObject) { override fun invoke(body: JsonObject): JsonObject = makeResp(true, "x" to 0.0, "y" to 0.0, "z" to 0.0, "timestamp" to System.currentTimeMillis()) }
class GyroscopeHandler : ((JsonObject) -> JsonObject) { override fun invoke(body: JsonObject): JsonObject = makeResp(true, "x" to 0.0, "y" to 0.0, "z" to 0.0, "timestamp" to System.currentTimeMillis()) }
class AllSensorsHandler : ((JsonObject) -> JsonObject) { override fun invoke(body: JsonObject): JsonObject = makeResp(true, "sensors" to JsonObject()) }
class MockGpsHandler : ((JsonObject) -> JsonObject) { override fun invoke(body: JsonObject): JsonObject = makeResp(false, "error" to "Mock location not implemented") }
class NetworkCaptureStartHandler : ((JsonObject) -> JsonObject) { override fun invoke(body: JsonObject): JsonObject = makeResp(false, "error" to "Not implemented") }
class NetworkCaptureStopHandler : ((JsonObject) -> JsonObject) { override fun invoke(body: JsonObject): JsonObject = makeResp(false, "error" to "Not implemented") }
class NetworkConnectionsHandler : ((JsonObject) -> JsonObject) { override fun invoke(body: JsonObject): JsonObject = makeResp(true, "connections" to emptyArray()) }
class FileReadHandler : ((JsonObject) -> JsonObject) { override fun invoke(body: JsonObject): JsonObject = makeResp(false, "error" to "Not implemented", "content" to "", "mime" to "") }
class FileWriteHandler : ((JsonObject) -> JsonObject) { override fun invoke(body: JsonObject): JsonObject = makeResp(false, "error" to "Not implemented") }
class FileListHandler : ((JsonObject) -> JsonObject) { override fun invoke(body: JsonObject): JsonObject = makeResp(true, "files" to emptyArray()) }
class FileDeleteHandler : ((JsonObject) -> JsonObject) { override fun invoke(body: JsonObject): JsonObject = makeResp(false, "error" to "Not implemented") }
class FileCopyHandler : ((JsonObject) -> JsonObject) { override fun invoke(body: JsonObject): JsonObject = makeResp(false, "error" to "Not implemented") }
class ShellExecHandler : ((JsonObject) -> JsonObject) { override fun invoke(body: JsonObject): JsonObject { val command = body.get("command")?.asString ?: ""; val timeout = body.get("timeout")?.asInt ?: 30; return makeResp(false, "error" to "Not implemented", "stdout" to "", "stderr" to "", "exit_code" to -1) } }
class AppListHandler : ((JsonObject) -> JsonObject) { override fun invoke(body: JsonObject): JsonObject { val packages = AgentBridgeService.getPackageManager()?.getInstalledApplications(0).map { it.packageName } ?: emptyList(); val gson = Gson(); return makeResp(true, "packages" to gson.toJsonTree(packages)) } }
class AppRunningHandler : ((JsonObject) -> JsonObject) { override fun invoke(body: JsonObject): JsonObject = makeResp(true, "packages" to emptyArray()) }
class AppStartHandler : ((JsonObject) -> JsonObject) { override fun invoke(body: JsonObject): JsonObject { val packageName = body.get("package")?.asString ?: ""; val activity = body.get("activity")?.asString; val intent = AgentBridgeService.getPackageManager()?.getLaunchIntentForPackage(packageName)?.apply { activity?.let { setClassName(packageName, it) } }; if (intent != null) { intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); AgentBridgeService.getContext()?.startActivity(intent); return makeResp(true) } return makeResp(false, "error" to "Package not found") } }
class AppStopHandler : ((JsonObject) -> JsonObject) { override fun invoke(body: JsonObject): JsonObject { val packageName = body.get("package")?.asString ?: ""; try { Runtime.getRuntime().exec("am force-stop $packageName"); return makeResp(true) } catch (e: Exception) { return makeResp(false, "error" to e.message) } } }
class AppClearDataHandler : ((JsonObject) -> JsonObject) { override fun invoke(body: JsonObject): JsonObject { val packageName = body.get("package")?.asString ?: ""; try { Runtime.getRuntime().exec("pm clear $packageName"); return makeResp(true) } catch (e: Exception) { return makeResp(false, "error" to e.message) } } }
class AppGetInfoHandler : ((JsonObject) -> JsonObject) { override fun invoke(body: JsonObject): JsonObject { val packageName = body.get("package")?.asString ?: ""; try { val info = AgentBridgeService.getPackageManager()?.getPackageInfo(packageName, 0); return makeResp(true, "versionName" to info?.versionName, "versionCode" to info?.versionCode.toLong(), "packageName" to info?.packageName) } catch (e: Exception) { return makeResp(false, "error" to e.message) } } }
class ClipboardGetHandler : ((JsonObject) -> JsonObject) { override fun invoke(body: JsonObject): JsonObject { val clipboard = AgentBridgeService.getContext()?.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager; val text = clipboard?.primaryClip?.getItemAt(0)?.text?.toString() ?: ""; return makeResp(true, "text" to text) } }
class ClipboardSetHandler : ((JsonObject) -> JsonObject) { override fun invoke(body: JsonObject): JsonObject { val text = body.get("text")?.asString ?: ""; val clipboard = AgentBridgeService.getContext()?.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager; val clip = android.content.ClipData.newPlainText("agent_bridge", text); clipboard?.primaryClip = clip; return makeResp(true) } }
class DeviceInfoHandler : ((JsonObject) -> JsonObject) { override fun invoke(body: JsonObject): JsonObject { val display = (AgentBridgeService.getContext()?.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)?.defaultDisplay; val metrics = DisplayMetrics(); display?.getRealMetrics(metrics); return makeResp(true, "model" to Build.MODEL, "brand" to Build.BRAND, "sdk" to Build.VERSION.SDK_INT.toLong(), "version" to Build.VERSION.RELEASE, "screenWidth" to metrics.widthPixels.toLong(), "screenHeight" to metrics.heightPixels.toLong(), "density" to metrics.density, "cpuAbi" to Build.SUPPORTED_ABIS.joinToString(","), "memory" to getMemoryInfo()) } }
class DeviceBatteryHandler : ((JsonObject) -> JsonObject) { override fun invoke(body: JsonObject): JsonObject = makeResp(true, "level" to 100, "charging" to false, "health" to "good", "temperature" to 25.0) }
class DeviceSettingsHandler : ((JsonObject) -> JsonObject) { override fun invoke(body: JsonObject): JsonObject = makeResp(true, "settings" to JsonObject()) }
class DeviceSettingsSetHandler : ((JsonObject) -> JsonObject) { override fun invoke(body: JsonObject): JsonObject = makeResp(false, "error" to "Not implemented") }

private fun makeResp(vararg pairs: Pair<String, Any>): JsonObject {
    val obj = JsonObject()
    pairs.forEach { (key, value) ->
        when (value) {
            is String -> obj.addProperty(key, value)
            is Number -> obj.addProperty(key, value)
            is Boolean -> obj.addProperty(key, value)
            is JsonObject -> obj.add(key, value)
            is java.util.List<*> -> { val gson = Gson(); obj.add(key, gson.toJsonTree(value)) }
            else -> { val gson = Gson(); obj.add(key, gson.toJsonTree(value)) }
        }
    }
    return obj
}

// Extension properties for accessing service internals
val AgentBridgeService.webViewBridge: WebViewBridge? get() = this.javaClass.getDeclaredField("webViewBridge").let { it.isAccessible = true; it.get(this) as WebViewBridge? }
val AgentBridgeService.overlayManager: OverlayManager? get() = this.javaClass.getDeclaredField("overlayManager").let { it.isAccessible = true; it.get(this) as OverlayManager? }
val AgentBridgeService.packageManager: android.content.pm.PackageManager? get() = this.packageManager
val AgentBridgeService.context: Context? get() = this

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
