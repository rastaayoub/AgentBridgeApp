package com.agent.bridge

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.google.gson.JsonObject

class AccessibilityBridge {

    fun getRootNodeInfo(): AccessibilityNodeInfo? = null
    
    fun findNodesByText(text: String): List<AccessibilityNodeInfo> = emptyList()
    
    fun findNodesById(id: String): List<AccessibilityNodeInfo> = emptyList()
    
    fun performClick(node: AccessibilityNodeInfo): Boolean = false
    
    fun performLongClick(node: AccessibilityNodeInfo): Boolean = false
    
    fun setText(node: AccessibilityNodeInfo, text: String): Boolean = false
    
    fun getUiTree(): JsonObject = JsonObject()
}
