package com.agent.bridge

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import timber.log.Timber

class AccessibilityBridgeService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() { Timber.i("Accessibility service interrupted") }
    override fun onServiceConnected() { super.onServiceConnected(); Timber.i("Accessibility service connected") }
}
