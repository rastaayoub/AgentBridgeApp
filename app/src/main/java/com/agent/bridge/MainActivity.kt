package com.agent.bridge

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import android.Manifest
import timber.log.Timber

class MainActivity : AppCompatActivity() {

    private lateinit var tvStatus: TextView
    private lateinit var tvServerStatus: TextView
    private lateinit var btnStartServer: Button
    private lateinit var btnAccessibility: Button
    private lateinit var btnOverlay: Button

    private val OVERLAY_PERMISSION_REQUEST = 1001
    private val ACCESSIBILITY_REQUEST = 1002

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvStatus = findViewById(R.id.tvStatus)
        tvServerStatus = findViewById(R.id.tvServerStatus)
        btnStartServer = findViewById(R.id.btnStartServer)
        btnAccessibility = findViewById(R.id.btnAccessibility)
        btnOverlay = findViewById(R.id.btnOverlay)

        btnStartServer.setOnClickListener { toggleServer() }
        btnAccessibility.setOnClickListener { openAccessibilitySettings() }
        btnOverlay.setOnClickListener { requestOverlayPermission() }

        updateUI()
    }

    override fun onResume() {
        super.onResume()
        updateUI()
    }

    private fun updateUI() {
        val isOverlayGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Settings.canDrawOverlays(this)
        } else {
            true
        }
        
        val isAccessibilityEnabled = isAccessibilityServiceEnabled()
        
        btnOverlay.text = if (isOverlayGranted) "Overlay Enabled" else "Enable Overlay"
        btnOverlay.isEnabled = !isOverlayGranted
        
        btnAccessibility.text = if (isAccessibilityEnabled) "Accessibility Enabled" else "Enable Accessibility"
        btnAccessibility.isEnabled = !isAccessibilityEnabled
    }

    private fun isAccessibilityServiceEnabled(): Boolean {
        val accessibilityManager = getSystemService(ACCESSIBILITY_SERVICE) as android.view.accessibility.AccessibilityManager
        val services = accessibilityManager.getEnabledAccessibilityServiceList(android.view.accessibility.AccessibilityServiceInfo.FEEDBACK_GENERIC)
        return services?.any { it.id.contains("AccessibilityBridgeService") } ?: false
    }

    private fun toggleServer() {
        val intent = Intent(this, AgentBridgeService::class.java)
        if (AgentBridgeService.isRunning()) {
            intent.action = AgentBridgeService.ACTION_STOP_SERVER
            stopService(intent)
            tvServerStatus.text = "Server: Stopped"
            btnStartServer.text = "Start Server"
            Timber.i("Server stopped")
        } else {
            intent.action = AgentBridgeService.ACTION_START_SERVER
            startForegroundService(intent)
            tvServerStatus.text = "Server: Running on port 8088"
            btnStartServer.text = "Stop Server"
            Timber.i("Server started")
        }
    }

    private fun openAccessibilitySettings() {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        startActivityForResult(intent, ACCESSIBILITY_REQUEST)
    }

    private fun requestOverlayPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            if (!Settings.canDrawOverlays(this)) {
                val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
                    .apply { data = Uri.parse("package:$packageName") }
                startActivityForResult(intent, OVERLAY_PERMISSION_REQUEST)
            }
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        updateUI()
    }
}
