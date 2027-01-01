package com.agent.bridge

import android.content.Context
import android.webkit.WebView
import com.google.gson.JsonObject

class WebViewBridge(private val context: Context) {
    private var webView: WebView? = null
    fun initializeWebView(): WebView { webView = WebView(context).apply { settings.javaScriptEnabled = true }; return webView!! }
    fun getWebView(): WebView? = webView
    fun evaluateJavascript(jsCode: String): String = ""
    fun getDom(): String = ""
    fun querySelector(selector: String): List<Any> = emptyList()
    fun setInput(selector: String, value: String): Boolean = false
    fun clickElement(selector: String): Boolean = false
    fun waitForElement(selector: String, timeout: Int): Boolean = false
}
