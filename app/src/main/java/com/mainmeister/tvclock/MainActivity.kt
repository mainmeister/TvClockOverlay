package com.mainmeister.tvclock

import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: ClockPrefs

    private lateinit var tvPermissionStatus: TextView
    private lateinit var btnGrantPermission: Button
    private lateinit var btnToggleOverlay: Button
    private lateinit var btnToggleBoot: Button
    private lateinit var btnToggleApi: Button
    private lateinit var tvApiInfo: TextView
    private lateinit var tvPositionSummary: TextView

    private lateinit var btnPosTop: Button
    private lateinit var btnPosBottom: Button
    private lateinit var btnPosLeft: Button
    private lateinit var btnPosRight: Button
    private lateinit var btnPosCenter: Button

    private lateinit var tvFontValue: TextView
    private lateinit var tvOpacityValue: TextView
    private lateinit var tvMarginValue: TextView
    private lateinit var btnToggleShadow: Button

    private lateinit var colorButtons: List<Pair<Button, Int>>

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            refreshUi()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        prefs = ClockPrefs(this)
        bindViews()
        wireActions()
        refreshUi()
        if (prefs.apiEnabled || (prefs.overlayEnabled && Settings.canDrawOverlays(this))) {
            syncService()
        }
    }

    override fun onStart() {
        super.onStart()
        ContextCompat.registerReceiver(
            this,
            stateReceiver,
            IntentFilter(ClockOverlayService.ACTION_STATE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    override fun onStop() {
        try {
            unregisterReceiver(stateReceiver)
        } catch (_: IllegalArgumentException) {
        }
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        refreshUi()
    }

    private fun bindViews() {
        tvPermissionStatus = findViewById(R.id.tvPermissionStatus)
        btnGrantPermission = findViewById(R.id.btnGrantPermission)
        btnToggleOverlay = findViewById(R.id.btnToggleOverlay)
        btnToggleBoot = findViewById(R.id.btnToggleBoot)
        btnToggleApi = findViewById(R.id.btnToggleApi)
        tvApiInfo = findViewById(R.id.tvApiInfo)
        tvPositionSummary = findViewById(R.id.tvPositionSummary)

        btnPosTop = findViewById(R.id.btnPosTop)
        btnPosBottom = findViewById(R.id.btnPosBottom)
        btnPosLeft = findViewById(R.id.btnPosLeft)
        btnPosRight = findViewById(R.id.btnPosRight)
        btnPosCenter = findViewById(R.id.btnPosCenter)

        tvFontValue = findViewById(R.id.tvFontValue)
        tvOpacityValue = findViewById(R.id.tvOpacityValue)
        tvMarginValue = findViewById(R.id.tvMarginValue)
        btnToggleShadow = findViewById(R.id.btnToggleShadow)

        val presetsByName = ClockPrefs.COLOR_PRESETS.associate { it.name to it.argb }
        colorButtons = listOf(
            findViewById<Button>(R.id.btnColorWhite) to presetsByName.getValue("White"),
            findViewById<Button>(R.id.btnColorSilver) to presetsByName.getValue("Silver"),
            findViewById<Button>(R.id.btnColorAmber) to presetsByName.getValue("Amber"),
            findViewById<Button>(R.id.btnColorCyan) to presetsByName.getValue("Cyan"),
            findViewById<Button>(R.id.btnColorMint) to presetsByName.getValue("Mint"),
            findViewById<Button>(R.id.btnColorCoral) to presetsByName.getValue("Coral")
        )
    }

    private fun wireActions() {
        btnGrantPermission.setOnClickListener { openOverlayPermissionSettings() }

        btnToggleOverlay.setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(
                    this,
                    "Please grant overlay permission first (or use the ADB command shown).",
                    Toast.LENGTH_LONG
                ).show()
                openOverlayPermissionSettings()
                return@setOnClickListener
            }
            prefs.overlayEnabled = !prefs.overlayEnabled
            syncService()
            refreshUi()
        }

        btnToggleBoot.setOnClickListener {
            prefs.autoStartOnBoot = !prefs.autoStartOnBoot
            refreshUi()
        }

        btnToggleApi.setOnClickListener {
            prefs.apiEnabled = !prefs.apiEnabled
            syncService()
            refreshUi()
        }

        btnPosTop.setOnClickListener { onPositionClicked(PositionKey.TOP) }
        btnPosBottom.setOnClickListener { onPositionClicked(PositionKey.BOTTOM) }
        btnPosLeft.setOnClickListener { onPositionClicked(PositionKey.LEFT) }
        btnPosRight.setOnClickListener { onPositionClicked(PositionKey.RIGHT) }
        btnPosCenter.setOnClickListener { onPositionClicked(PositionKey.CENTER) }

        findViewById<Button>(R.id.btnFontMinus).setOnClickListener {
            prefs.fontSizeSp -= 4
            onAppearanceChanged()
        }
        findViewById<Button>(R.id.btnFontPlus).setOnClickListener {
            prefs.fontSizeSp += 4
            onAppearanceChanged()
        }

        findViewById<Button>(R.id.btnOpacityMinus).setOnClickListener {
            prefs.opacityPercent -= 10
            onAppearanceChanged()
        }
        findViewById<Button>(R.id.btnOpacityPlus).setOnClickListener {
            prefs.opacityPercent += 10
            onAppearanceChanged()
        }

        findViewById<Button>(R.id.btnMarginMinus).setOnClickListener {
            prefs.marginDp -= 8
            onAppearanceChanged()
        }
        findViewById<Button>(R.id.btnMarginPlus).setOnClickListener {
            prefs.marginDp += 8
            onAppearanceChanged()
        }

        colorButtons.forEach { (button, color) ->
            button.setOnClickListener {
                prefs.textColor = color
                onAppearanceChanged()
            }
        }

        btnToggleShadow.setOnClickListener {
            prefs.dropShadow = !prefs.dropShadow
            onAppearanceChanged()
        }
    }

    private fun onPositionClicked(which: PositionKey) {
        prefs.togglePosition(which)
        if (prefs.overlayEnabled) {
            syncService()
        }
        refreshUi()
    }

    private fun onAppearanceChanged() {
        if (prefs.overlayEnabled) {
            syncService()
        }
        refreshUi()
    }

    private fun refreshUi() {
        val hasPermission = Settings.canDrawOverlays(this)
        if (hasPermission) {
            tvPermissionStatus.text = "Overlay Permission: Granted"
            tvPermissionStatus.setTextColor(ContextCompat.getColor(this, R.color.tv_status_ok))
            btnGrantPermission.isEnabled = false
            btnGrantPermission.alpha = 0.5f
        } else {
            tvPermissionStatus.text = "Overlay Permission: Required"
            tvPermissionStatus.setTextColor(ContextCompat.getColor(this, R.color.tv_status_warn))
            btnGrantPermission.isEnabled = true
            btnGrantPermission.alpha = 1.0f
        }

        btnToggleOverlay.isSelected = prefs.overlayEnabled
        btnToggleOverlay.text = if (prefs.overlayEnabled) {
            "Overlay Active: ON"
        } else {
            "Overlay Active: OFF"
        }

        btnToggleBoot.isSelected = prefs.autoStartOnBoot
        btnToggleBoot.text = if (prefs.autoStartOnBoot) {
            "Auto-Start on TV Boot: ON"
        } else {
            "Auto-Start on TV Boot: OFF"
        }

        btnToggleApi.isSelected = prefs.apiEnabled
        btnToggleApi.text = if (prefs.apiEnabled) {
            "Remote API: ON"
        } else {
            "Remote API: OFF"
        }

        val ip = ClockHttpServer.getLocalIpv4Address() ?: "<TV_IP>"
        val port = ClockPrefs.API_PORT
        tvApiInfo.text = if (prefs.apiEnabled) {
            "Web UI: http://$ip:$port  |  API: curl http://$ip:$port/toggle"
        } else {
            "Remote Web / API server is disabled."
        }

        btnPosTop.isSelected = prefs.posTop
        btnPosBottom.isSelected = prefs.posBottom
        btnPosLeft.isSelected = prefs.posLeft
        btnPosRight.isSelected = prefs.posRight
        btnPosCenter.isSelected = prefs.posCenter
        tvPositionSummary.text = "Resolved: ${prefs.positionLabel()}"

        tvFontValue.text = "${prefs.fontSizeSp} sp"
        tvOpacityValue.text = "${prefs.opacityPercent}%"
        tvMarginValue.text = "${prefs.marginDp} dp"

        colorButtons.forEach { (button, color) ->
            button.isSelected = (prefs.textColor == color)
        }

        btnToggleShadow.isSelected = prefs.dropShadow
        btnToggleShadow.text = if (prefs.dropShadow) {
            "Drop Shadow: ON"
        } else {
            "Drop Shadow: OFF"
        }
    }

    private fun syncService() {
        val needsService = prefs.apiEnabled || (prefs.overlayEnabled && Settings.canDrawOverlays(this))
        val intent = Intent(this, ClockOverlayService::class.java).apply {
            action = ClockOverlayService.ACTION_SYNC
        }
        if (needsService) {
            ContextCompat.startForegroundService(this, intent)
        } else {
            stopService(intent)
        }
    }

    private fun openOverlayPermissionSettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName")
        )
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(
                this,
                "Google TV settings hid this screen. Grant via ADB command shown above.",
                Toast.LENGTH_LONG
            ).show()
        }
    }
}
