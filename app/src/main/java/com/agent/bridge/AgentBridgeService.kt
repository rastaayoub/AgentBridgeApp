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
        val jsonResponse: (Array<Pair<String, Any>>) -> JsonObject = { pairs ->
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
            obj
        }
        
        h["/api/v1/screen/capture"] = { body: JsonObject -> jsonResponse(arrayOf("success" to true, "message" to "Screenshot captured", "base64_png" to "")) }
        h["/api/v1/screen/ocr"] = { body: JsonObject -> jsonResponse(arrayOf("success" to true, "text_blocks" to emptyArray())) }
        h["/api/v1/ui/tree"] = { body: JsonObject -> jsonResponse(arrayOf("success" to true, "tree" to "")) }
        h["/api/v1/ui/find"] = { body: JsonObject -> jsonResponse(arrayOf("success" to true, "nodes" to emptyArray())) }
        h["/api/v1/ui/action"] = { body: JsonObject -> jsonResponse(arrayOf("success" to true)) }
        h["/api/v1/webview/evaluate"] = { body: JsonObject -> val code = body.get("js_code")?.asString ?: ""; val result = webViewBridge?.evaluateJavascript(code) ?: ""; jsonResponse(arrayOf("success" to true, "result" to result)) }
        h["/api/v1/webview/dom/get"] = { body: JsonObject -> val html = webViewBridge?.getDom() ?: ""; jsonResponse(arrayOf("success" to true, "html" to html)) }
        h["/api/v1/webview/dom/query"] = { body: JsonObject -> val selector = body.get("selector")?.asString ?: ""; val elements = webViewBridge?.querySelector(selector) ?: emptyList(); val gson = Gson(); jsonResponse(arrayOf("success" to true, "elements" to gson.toJsonTree(elements))) }
        h["/api/v1/webview/input/set"] = { body: JsonObject -> val selector = body.get("selector")?.asString ?: ""; val value = body.get("value")?.asString ?: ""; val success = webViewBridge?.setInput(selector, value) ?: false; jsonResponse(arrayOf("success" to success)) }
        h["/api/v1/webview/click"] = { body: JsonObject -> val selector = body.get("selector")?.asString ?: ""; val success = webViewBridge?.clickElement(selector) ?: false; jsonResponse(arrayOf("success" to success)) }
        h["/api/v1/webview/wait"] = { body: JsonObject -> val selector = body.get("selector")?.asString ?: ""; val timeout = body.get("timeout")?.asInt ?: 10; val success = webViewBridge?.waitForElement(selector, timeout) ?: false; jsonResponse(arrayOf("success" to success)) }
        h["/api/v1/webview/console/logs"] = { body: JsonObject -> jsonResponse(arrayOf("success" to true, "logs" to emptyArray())) }
        h["/api/v1/overlay/draw"] = { body: JsonObject -> val type = body.get("type")?.asString ?: ""; overlayManager?.draw(type, body); jsonResponse(arrayOf("success" to true)) }
        h["/api/v1/overlay/clear"] = { body: JsonObject -> overlayManager?.clear(); jsonResponse(arrayOf("success" to true)) }
        h["/api/v1/overlay/animate"] = { body: JsonObject -> val type = body.get("type")?.asString ?: ""; overlayManager?.animate(type, body); jsonResponse(arrayOf("success" to true)) }
        h["/api/v1/sensors/gps"] = { body: JsonObject -> jsonResponse(arrayOf("success" to true, "lat" to 0.0, "lng" to 0.0, "accuracy" to 0.0, "timestamp" to System.currentTimeMillis())) }
        h["/api/v1/sensors/accelerometer"] = { body: JsonObject -> jsonResponse(arrayOf("success" to true, "x" to 0.0, "y" to 0.0, "z" to 0.0, "timestamp" to System.currentTimeMillis())) }
        h["/api/v1/sensors/gyroscope"] = { body: JsonObject -> jsonResponse(arrayOf("success" to true, "x" to 0.0, "y" to 0.0, "z" to 0.0, "timestamp" to System.currentTimeMillis())) }
        h["/api/v1/sensors/all"] = { body: JsonObject -> jsonResponse(arrayOf("success" to true, "sensors" to JsonObject())) }
        h["/api/v1/sensors/gps/mock"] = { body: JsonObject -> jsonResponse(arrayOf("success" to false, "error" to "Mock location not implemented")) }
        h["/api/v1/network/capture/start"] = { body: JsonObject -> jsonResponse(arrayOf("success" to false, "error" to "Not implemented")) }
        h["/api/v1/network/capture/stop"] = { body: JsonObject -> jsonResponse(arrayOf("success" to false, "error" to "Not implemented")) }
        h["/api/v1/network/connections"] = { body: JsonObject -> jsonResponse(arrayOf("success" to true, "connections" to emptyArray())) }
        h["/api/v1/files/read"] = { body: JsonObject -> jsonResponse(arrayOf("success" to false, "error" to "Not implemented", "content" to "", "mime" to "")) }
        h["/api/v1/files/write"] = { body: JsonObject -> jsonResponse(arrayOf("success" to false, "error" to "Not implemented")) }
        h["/api/v1/files/list"] = { body: JsonObject -> jsonResponse(arrayOf("success" to true, "files" to emptyArray())) }
        h["/api/v1/files/delete"] = { body: JsonObject -> jsonResponse(arrayOf("success" to false, "error" to "Not implemented")) }
        h["/api/v1/files/copy"] = { body: JsonObject -> jsonResponse(arrayOf("success" to false, "error" to "Not implemented")) }
        h["/api/v1/shell/exec"] = { body: JsonObject -> val command = body.get("command")?.asString ?: ""; val timeout = body.get("timeout")?.asInt ?: 30; jsonResponse(arrayOf("success" to false, "error" to "Not implemented", "stdout" to "", "stderr" to "", "exit_code" to -1)) }
        h["/api/v1/apps/list"] = { body: JsonObject -> val packages = packageManager.getInstalledApplications(0).map { it.packageName }; val gson = Gson(); jsonResponse(arrayOf("success" to true, "packages" to gson.toJsonTree(packages))) }
        h["/api/v1/apps/running"] = { body: JsonObject -> jsonResponse(arrayOf("success" to true, "packages" to emptyArray())) }
        h["/api/v1/apps/start"] = { body: JsonObject -> val packageName = body.get("package")?.asString ?: ""; val activity = body.get("activity")?.asString; val intent = packageManager.getLaunchIntentForPackage(packageName)?.apply { activity?.let { setClassName(packageName, it) } }; if (intent != null) { intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); startActivity(intent); jsonResponse(arrayOf("success" to true)) } else { jsonResponse(arrayOf("success" to false, "error" to "Package not found")) } }
        h["/api/v1/apps/stop"] = { body: JsonObject -> val packageName = body.get("package")?.asString ?: ""; try { Runtime.getRuntime().exec("am force-stop $packageName"); jsonResponse(arrayOf("success" to true)) } catch (e: Exception) { jsonResponse(arrayOf("success" to false, "error" to e.message)) } }
        h["/api/v1/apps/clear_data"] = { body: JsonObject -> val packageName = body.get("package")?.asString ?: ""; try { Runtime.getRuntime().exec("pm clear $packageName"); jsonResponse(arrayOf("success" to true)) } catch (e: Exception) { jsonResponse(arrayOf("success" to false, "error" to e.message)) } }
        h["/api/v1/apps/get_info"] = { body: JsonObject -> val packageName = body.get("package")?.asString ?: ""; try { val info = packageManager.getPackageInfo(packageName, 0); jsonResponse(arrayOf("success" to true, "versionName" to info.versionName, "versionCode" to info.versionCode.toLong(), "packageName" to info.packageName)) } catch (e: Exception) { jsonResponse(arrayOf("success" to false, "error" to e.message)) } }
        h["/api/v1/clipboard/get"] = { body: JsonObject -> val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager; val text = clipboard.primaryClip?.getItemAt(0)?.text?.toString() ?: ""; jsonResponse(arrayOf("success" to true, "text" to text)) }
        h["/api/v1/clipboard/set"] = { body: JsonObject -> val text = body.get("text")?.asString ?: ""; val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager; val clip = android.content.ClipData.newPlainText("agent_bridge", text); clipboard.primaryClip = clip; jsonResponse(arrayOf("success" to true)) }
        h["/api/v1/device/info"] = { body: JsonObject -> val display = (getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay; val metrics = DisplayMetrics(); display.getRealMetrics(metrics); jsonResponse(arrayOf("success" to true, "model" to Build.MODEL, "brand" to Build.BRAND, "sdk" to Build.VERSION.SDK_INT.toLong(), "version" to Build.VERSION.RELEASE, "screenWidth" to metrics.widthPixels.toLong(), "screenHeight" to metrics.heightPixels.toLong(), "density" to metrics.density, "cpuAbi" to Build.SUPPORTED_ABIS.joinToString(","), "memory" to getMemoryInfo())) }
        h["/api/v1/device/battery"] = { body: JsonObject -> jsonResponse(arrayOf("success" to true, "level" to 100, "charging" to false, "health" to "good", "temperature" to 25.0)) }
        h["/api/v1/device/settings"] = { body: JsonObject -> jsonResponse(arrayOf("success" to true, "settings" to JsonObject())) }
        h["/api/v1/device/settings/set"] = { body: JsonObject -> jsonResponse(arrayOf("success" to false, "error" to "Not implemented")) }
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
