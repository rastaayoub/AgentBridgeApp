package com.agent.bridge

import android.content.Context
import com.google.gson.JsonObject

class NetworkBridge(private val context: Context) {
    fun startCapture(): JsonObject = JsonObject().apply { addProperty("success", false); addProperty("error", "Not implemented") }
    fun stopCapture(): JsonObject = JsonObject().apply { addProperty("success", false); addProperty("error", "Not implemented") }
    fun getConnections(): JsonObject = JsonObject().apply { addProperty("success", true); addProperty("connections", "") }
    fun makeRequest(url: String, method: String, headers: Map<String, String>, body: String?): JsonObject = JsonObject().apply { addProperty("success", false); addProperty("error", "Not implemented") }
}
