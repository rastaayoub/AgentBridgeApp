package com.agent.bridge

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import timber.log.Timber

class AccessibilityBridgeService : AccessibilityService() {

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Handle accessibility events
    }

    override fun onInterrupt() {
        Timber.i("Accessibility service interrupted")
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        Timber.i("Accessibility service connected")
    }

    override fun getRootInActiveWindow(): AccessibilityNodeInfo? {
        return super.getRootInActiveWindow()
    }
}
