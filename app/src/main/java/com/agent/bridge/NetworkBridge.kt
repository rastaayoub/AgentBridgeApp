package com.agent.bridge

import android.content.Context
import com.google.gson.JsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

class NetworkBridge(private val context: Context) {

    private val client = OkHttpClient()

    fun startCapture(): JsonObject {
        return JsonObject().apply {
            addProperty("success", false)
            addProperty("error", "Not implemented")
        }
    }

    fun stopCapture(): JsonObject {
        return JsonObject().apply {
            addProperty("success", false)
            addProperty("error", "Not implemented")
        }
    }

    fun getConnections(): JsonObject {
        return JsonObject().apply {
            addProperty("success", true)
            addProperty("connections", "")
        }
    }

    fun makeRequest(url: String, method: String, headers: Map<String, String>, body: String?): JsonObject {
        return JsonObject().apply {
            addProperty("success", false)
            addProperty("error", "Not implemented")
        }
    }
}
