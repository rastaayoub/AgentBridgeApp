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
        val hScreenCapture: (JsonObject) -> JsonObject = { body -> makeResp(true, "Screenshot captured", "base64_png" to "") }
        val hScreenOcr: (JsonObject) -> JsonObject = { body -> makeResp(true, "text_blocks" to emptyArray()) }
        val hUiTree: (JsonObject) -> JsonObject = { body -> makeResp(true, "tree" to "") }
        val hUiFind: (JsonObject) -> JsonObject = { body -> makeResp(true, "nodes" to emptyArray()) }
        val hUiAction: (JsonObject) -> JsonObject = { body -> makeResp(true) }
        val hWebviewEvaluate: (JsonObject) -> JsonObject = { body -> val code = body.get("js_code")?.asString ?: ""; val result = webViewBridge?.evaluateJavascript(code) ?: ""; makeResp(true, "result" to result) }
        val hWebviewDomGet: (JsonObject) -> JsonObject = { body -> val html = webViewBridge?.getDom() ?: ""; makeResp(true, "html" to html) }
        val hWebviewDomQuery: (JsonObject) -> JsonObject = { body -> val selector = body.get("selector")?.asString ?: ""; val elements = webViewBridge?.querySelector(selector) ?: emptyList(); val gson = Gson(); makeResp(true, "elements" to gson.toJsonTree(elements)) }
        val hWebviewInputSet: (JsonObject) -> JsonObject = { body -> val selector = body.get("selector")?.asString ?: ""; val value = body.get("value")?.asString ?: ""; val success = webViewBridge?.setInput(selector, value) ?: false; makeResp(success) }
        val hWebviewClick: (JsonObject) -> JsonObject = { body -> val selector = body.get("selector")?.asString ?: ""; val success = webViewBridge?.clickElement(selector) ?: false; makeResp(success) }
        val hWebviewWait: (JsonObject) -> JsonObject = { body -> val selector = body.get("selector")?.asString ?: ""; val timeout = body.get("timeout")?.asInt ?: 10; val success = webViewBridge?.waitForElement(selector, timeout) ?: false; makeResp(success) }
        val hWebviewConsoleLogs: (JsonObject) -> JsonObject = { body -> makeResp(true, "logs" to emptyArray()) }
        val hOverlayDraw: (JsonObject) -> JsonObject = { body -> val type = body.get("type")?.asString ?: ""; overlayManager?.draw(type, body); makeResp(true) }
        val hOverlayClear: (JsonObject) -> JsonObject = { body -> overlayManager?.clear(); makeResp(true) }
        val hOverlayAnimate: (JsonObject) -> JsonObject = { body -> val type = body.get("type")?.asString ?: ""; overlayManager?.animate(type, body); makeResp(true) }
        val hGps: (JsonObject) -> JsonObject = { body -> makeResp(true, "lat" to 0.0, "lng" to 0.0, "accuracy" to 0.0, "timestamp" to System.currentTimeMillis()) }
        val hAccelerometer: (JsonObject) -> JsonObject = { body -> makeResp(true, "x" to 0.0, "y" to 0.0, "z" to 0.0, "timestamp" to System.currentTimeMillis()) }
        val hGyroscope: (JsonObject) -> JsonObject = { body -> makeResp(true, "x" to 0.0, "y" to 0.0, "z" to 0.0, "timestamp" to System.currentTimeMillis()) }
        val hAllSensors: (JsonObject) -> JsonObject = { body -> makeResp(true, "sensors" to JsonObject()) }
        val hMockGps: (JsonObject) -> JsonObject = { body -> makeResp(false, "error" to "Mock location not implemented") }
        val hNetworkCaptureStart: (JsonObject) -> JsonObject = { body -> makeResp(false, "error" to "Not implemented") }
        val hNetworkCaptureStop: (JsonObject) -> JsonObject = { body -> makeResp(false, "error" to "Not implemented") }
        val hNetworkConnections: (JsonObject) -> JsonObject = { body -> makeResp(true, "connections" to emptyArray()) }
        val hFileRead: (JsonObject) -> JsonObject = { body -> makeResp(false, "error" to "Not implemented", "content" to "", "mime" to "") }
        val hFileWrite: (JsonObject) -> JsonObject = { body -> makeResp(false, "error" to "Not implemented") }
        val hFileList: (JsonObject) -> JsonObject = { body -> makeResp(true, "files" to emptyArray()) }
        val hFileDelete: (JsonObject) -> JsonObject = { body -> makeResp(false, "error" to "Not implemented") }
        val hFileCopy: (JsonObject) -> JsonObject = { body -> makeResp(false, "error" to "Not implemented") }
        val hShellExec: (JsonObject) -> JsonObject = { body -> val command = body.get("command")?.asString ?: ""; val timeout = body.get("timeout")?.asInt ?: 30; makeResp(false, "error" to "Not implemented", "stdout" to "", "stderr" to "", "exit_code" to -1) }
        val hAppList: (JsonObject) -> JsonObject = { body -> val packages = packageManager.getInstalledApplications(0).map { it.packageName }; val gson = Gson(); makeResp(true, "packages" to gson.toJsonTree(packages)) }
        val hAppRunning: (JsonObject) -> JsonObject = { body -> makeResp(true, "packages" to emptyArray()) }
        val hAppStart: (JsonObject) -> JsonObject = { body -> val packageName = body.get("package")?.asString ?: ""; val activity = body.get("activity")?.asString; val intent = packageManager.getLaunchIntentForPackage(packageName)?.apply { activity?.let { setClassName(packageName, it) } }; if (intent != null) { intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); startActivity(intent); makeResp(true) } else { makeResp(false, "error" to "Package not found") } }
        val hAppStop: (JsonObject) -> JsonObject = { body -> val packageName = body.get("package")?.asString ?: ""; try { Runtime.getRuntime().exec("am force-stop $packageName"); makeResp(true) } catch (e: Exception) { makeResp(false, "error" to e.message) } }
        val hAppClearData: (JsonObject) -> JsonObject = { body -> val packageName = body.get("package")?.asString ?: ""; try { Runtime.getRuntime().exec("pm clear $packageName"); makeResp(true) } catch (e: Exception) { makeResp(false, "error" to e.message) } }
        val hAppGetInfo: (JsonObject) -> JsonObject = { body -> val packageName = body.get("package")?.asString ?: ""; try { val info = packageManager.getPackageInfo(packageName, 0); makeResp(true, "versionName" to info.versionName, "versionCode" to info.versionCode.toLong(), "packageName" to info.packageName) } catch (e: Exception) { makeResp(false, "error" to e.message) } }
        val hClipboardGet: (JsonObject) -> JsonObject = { body -> val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager; val text = clipboard.primaryClip?.getItemAt(0)?.text?.toString() ?: ""; makeResp(true, "text" to text) }
        val hClipboardSet: (JsonObject) -> JsonObject = { body -> val text = body.get("text")?.asString ?: ""; val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager; val clip = android.content.ClipData.newPlainText("agent_bridge", text); clipboard.primaryClip = clip; makeResp(true) }
        val hDeviceInfo: (JsonObject) -> JsonObject = { body -> val display = (getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay; val metrics = DisplayMetrics(); display.getRealMetrics(metrics); makeResp(true, "model" to Build.MODEL, "brand" to Build.BRAND, "sdk" to Build.VERSION.SDK_INT.toLong(), "version" to Build.VERSION.RELEASE, "screenWidth" to metrics.widthPixels.toLong(), "screenHeight" to metrics.heightPixels.toLong(), "density" to metrics.density, "cpuAbi" to Build.SUPPORTED_ABIS.joinToString(","), "memory" to getMemoryInfo()) }
        val hDeviceBattery: (JsonObject) -> JsonObject = { body -> makeResp(true, "level" to 100, "charging" to false, "health" to "good", "temperature" to 25.0) }
        val hDeviceSettings: (JsonObject) -> JsonObject = { body -> makeResp(true, "settings" to JsonObject()) }
        val hDeviceSettingsSet: (JsonObject) -> JsonObject = { body -> makeResp(false, "error" to "Not implemented") }

        h.put("/api/v1/screen/capture", hScreenCapture)
        h.put("/api/v1/screen/ocr", hScreenOcr)
        h.put("/api/v1/ui/tree", hUiTree)
        h.put("/api/v1/ui/find", hUiFind)
        h.put("/api/v1/ui/action", hUiAction)
        h.put("/api/v1/webview/evaluate", hWebviewEvaluate)
        h.put("/api/v1/webview/dom/get", hWebviewDomGet)
        h.put("/api/v1/webview/dom/query", hWebviewDomQuery)
        h.put("/api/v1/webview/input/set", hWebviewInputSet)
        h.put("/api/v1/webview/click", hWebviewClick)
        h.put("/api/v1/webview/wait", hWebviewWait)
        h.put("/api/v1/webview/console/logs", hWebviewConsoleLogs)
        h.put("/api/v1/overlay/draw", hOverlayDraw)
        h.put("/api/v1/overlay/clear", hOverlayClear)
        h.put("/api/v1/overlay/animate", hOverlayAnimate)
        h.put("/api/v1/sensors/gps", hGps)
        h.put("/api/v1/sensors/accelerometer", hAccelerometer)
        h.put("/api/v1/sensors/gyroscope", hGyroscope)
        h.put("/api/v1/sensors/all", hAllSensors)
        h.put("/api/v1/sensors/gps/mock", hMockGps)
        h.put("/api/v1/network/capture/start", hNetworkCaptureStart)
        h.put("/api/v1/network/capture/stop", hNetworkCaptureStop)
        h.put("/api/v1/network/connections", hNetworkConnections)
        h.put("/api/v1/files/read", hFileRead)
        h.put("/api/v1/files/write", hFileWrite)
        h.put("/api/v1/files/list", hFileList)
        h.put("/api/v1/files/delete", hFileDelete)
        h.put("/api/v1/files/copy", hFileCopy)
        h.put("/api/v1/shell/exec", hShellExec)
        h.put("/api/v1/apps/list", hAppList)
        h.put("/api/v1/apps/running", hAppRunning)
        h.put("/api/v1/apps/start", hAppStart)
        h.put("/api/v1/apps/stop", hAppStop)
        h.put("/api/v1/apps/clear_data", hAppClearData)
        h.put("/api/v1/apps/get_info", hAppGetInfo)
        h.put("/api/v1/clipboard/get", hClipboardGet)
        h.put("/api/v1/clipboard/set", hClipboardSet)
        h.put("/api/v1/device/info", hDeviceInfo)
        h.put("/api/v1/device/battery", hDeviceBattery)
        h.put("/api/v1/device/settings", hDeviceSettings)
        h.put("/api/v1/device/settings/set", hDeviceSettingsSet)
    }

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

    private fun getMemoryInfo(): JsonObject { val memoryInfo = android.app.ActivityManager.MemoryInfo(); (getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager).getMemoryInfo(memoryInfo); return JsonObject().apply { addProperty("total", memoryInfo.totalMem); addProperty("available", memoryInfo.availMem); addProperty("low", memoryInfo.lowMemory) } }
    private fun createNotificationChannel() { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) { val channel = NotificationChannel(CHANNEL_ID, "Agent Bridge Service", NotificationManager.IMPORTANCE_LOW).apply { description = "Agent Bridge background service"; setShowBadge(false) }; (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(channel) } }
    private fun showNotification(message: String) { val intent = Intent(this, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK }; val pendingIntent = PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT); val notification = NotificationCompat.Builder(this, CHANNEL_ID).setContentTitle("Agent Bridge").setContentText(message).setSmallIcon(android.R.drawable.ic_menu_manage).setContentIntent(pendingIntent).setOngoing(true).setPriority(NotificationCompat.PRIORITY_LOW).build(); if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) { startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) } else { startForeground(NOTIFICATION_ID, notification) } }
    private fun hideNotification() { stopForeground(true) }
    private fun getLocalIpAddress(): String { try { val interfaces = NetworkInterface.getNetworkInterfaces(); while (interfaces.hasMoreElements()) { val networkInterface = interfaces.nextElement(); val addresses = networkInterface.inetAddresses; while (addresses.hasMoreElements()) { val address = addresses.nextElement(); if (!address.isLoopbackAddress && address is java.net.Inet4Address) { return address.hostAddress } } } } catch (e: SocketException) { Timber.e(e, "Failed to get IP address") }; return "unknown" }
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onDestroy() { stopServer(); overlayManager?.clear(); Timber.i("AgentBridgeService destroyed"); super.onDestroy() }
}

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
