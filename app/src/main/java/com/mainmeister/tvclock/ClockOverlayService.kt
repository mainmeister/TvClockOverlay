package com.mainmeister.tvclock

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.WindowManager
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class ClockOverlayService : Service() {

    private lateinit var prefs: ClockPrefs
    private lateinit var windowManager: WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private var clockView: TextView? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var overlayAdded = false
    private var receiverRegistered = false
    private var httpServer: ClockHttpServer? = null

    private val timeFormat = SimpleDateFormat("hh:mm", Locale.US)

    private val timeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            updateClockText()
        }
    }

    override fun onCreate() {
        super.onCreate()
        prefs = ClockPrefs(this)
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        createNotificationChannel()
        startForegroundCompat()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            prefs.overlayEnabled = false
        }

        return if (syncState()) START_STICKY else START_NOT_STICKY
    }

    override fun onDestroy() {
        stopHttpServer()
        unregisterTimeReceiver()
        removeOverlay()
        super.onDestroy()
    }

    private fun syncState(allowStopHttpServer: Boolean = true): Boolean {
        val canDraw = Settings.canDrawOverlays(this)
        if (prefs.overlayEnabled && canDraw) {
            ensureOverlayAdded()
            applySettings()
            updateClockText()
            registerTimeReceiver()
        } else {
            unregisterTimeReceiver()
            removeOverlay()
        }

        if (prefs.apiEnabled) {
            startHttpServer()
        } else if (allowStopHttpServer) {
            stopHttpServer()
        }

        if (!prefs.overlayEnabled && !prefs.apiEnabled && allowStopHttpServer) {
            stopSelf()
            return false
        }

        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIF_ID, buildNotification())
        return true
    }

    private fun startHttpServer() {
        if (httpServer != null) return
        val server = ClockHttpServer(
            port = ClockPrefs.API_PORT,
            getStatus = { runOnMainBlocking { currentStatus() } },
            setOverlayVisible = { visible -> runOnMainBlocking { setOverlayVisibleOnMain(visible) } },
            toggleOverlayVisible = { runOnMainBlocking { setOverlayVisibleOnMain(!prefs.overlayEnabled) } },
            applyConfig = { update -> runOnMainBlocking { applyConfigOnMain(update) } }
        )
        try {
            server.start()
            httpServer = server
        } catch (_: Exception) {
            server.stop()
        }
    }

    private fun stopHttpServer() {
        httpServer?.stop()
        httpServer = null
    }

    private fun currentStatus(): StatusSnapshot {
        val hasPerm = Settings.canDrawOverlays(this)
        return StatusSnapshot(
            visible = prefs.overlayEnabled && hasPerm,
            overlayEnabled = prefs.overlayEnabled,
            hasOverlayPermission = hasPerm,
            autoStartOnBoot = prefs.autoStartOnBoot,
            apiEnabled = prefs.apiEnabled,
            apiPort = ClockPrefs.API_PORT,
            position = prefs.positionLabel(),
            posTop = prefs.posTop,
            posBottom = prefs.posBottom,
            posLeft = prefs.posLeft,
            posRight = prefs.posRight,
            posCenter = prefs.posCenter,
            fontSizeSp = prefs.fontSizeSp,
            opacityPercent = prefs.opacityPercent,
            marginDp = prefs.marginDp,
            textColor = prefs.textColorHex(),
            textColorName = prefs.textColorName(),
            dropShadow = prefs.dropShadow
        )
    }

    private fun applyConfigOnMain(update: ConfigUpdate): ConfigApplyResult {
        if (update.overlayEnabled == true && !Settings.canDrawOverlays(this)) {
            return ConfigApplyResult.Forbidden("Overlay permission not granted")
        }

        if (update.position != null && !prefs.setPositionByName(update.position)) {
            return ConfigApplyResult.BadRequest("Invalid position: ${update.position}")
        }

        if (update.togglePosition != null) {
            prefs.togglePosition(update.togglePosition)
        }

        if (update.posTop != null ||
            update.posBottom != null ||
            update.posLeft != null ||
            update.posRight != null ||
            update.posCenter != null
        ) {
            prefs.setPositionFlags(
                top = update.posTop ?: prefs.posTop,
                bottom = update.posBottom ?: prefs.posBottom,
                left = update.posLeft ?: prefs.posLeft,
                right = update.posRight ?: prefs.posRight,
                center = update.posCenter ?: prefs.posCenter
            )
        }

        update.overlayEnabled?.let { prefs.overlayEnabled = it }
        update.autoStartOnBoot?.let { prefs.autoStartOnBoot = it }
        update.fontSizeSp?.let { prefs.fontSizeSp = it }
        update.opacityPercent?.let { prefs.opacityPercent = it }
        update.marginDp?.let { prefs.marginDp = it }
        update.textColorArgb?.let { prefs.textColor = it }
        update.dropShadow?.let { prefs.dropShadow = it }

        val disablingApi = (update.apiEnabled == false && prefs.apiEnabled)
        update.apiEnabled?.let { prefs.apiEnabled = it }

        if (disablingApi) {
            syncState(allowStopHttpServer = false)
            sendBroadcast(Intent(ACTION_STATE_CHANGED).setPackage(packageName))
            mainHandler.postDelayed({ syncState(allowStopHttpServer = true) }, 250L)
        } else {
            syncState(allowStopHttpServer = true)
            sendBroadcast(Intent(ACTION_STATE_CHANGED).setPackage(packageName))
        }

        return ConfigApplyResult.Success(currentStatus())
    }

    private fun setOverlayVisibleOnMain(visible: Boolean): StatusSnapshot {
        if (visible && !Settings.canDrawOverlays(this)) {
            prefs.overlayEnabled = false
        } else {
            prefs.overlayEnabled = visible
        }
        syncState()
        sendBroadcast(Intent(ACTION_STATE_CHANGED).setPackage(packageName))
        return currentStatus()
    }

    private fun <T> runOnMainBlocking(block: () -> T): T {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            return block()
        }
        val latch = CountDownLatch(1)
        var result: T? = null
        var error: Throwable? = null
        mainHandler.post {
            try {
                result = block()
            } catch (t: Throwable) {
                error = t
            } finally {
                latch.countDown()
            }
        }
        latch.await(2, TimeUnit.SECONDS)
        error?.let { throw it }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startForegroundCompat() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIF_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "TV Clock Overlay",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps the transparent clock overlay visible on top of TV apps"
                setShowBadge(false)
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val launchIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val contentText = when {
            prefs.overlayEnabled && prefs.apiEnabled ->
                "Clock ON (${prefs.positionLabel()}) • API :${ClockPrefs.API_PORT}"
            prefs.apiEnabled ->
                "Clock OFF • API :${ClockPrefs.API_PORT}"
            else ->
                "Displaying clock (${prefs.positionLabel()})"
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("TV Clock Overlay")
            .setContentText(contentText)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun ensureOverlayAdded() {
        if (clockView != null) return

        val view = TextView(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            fontFeatureSettings = "tnum"
            includeFontPadding = false
        }
        applyTextStyle(view)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        populateLayoutParams(params)

        clockView = view
        layoutParams = params
        windowManager.addView(view, params)
        overlayAdded = true
    }

    private fun applySettings() {
        val view = clockView ?: return
        val params = layoutParams ?: return

        applyTextStyle(view)
        populateLayoutParams(params)

        if (overlayAdded) {
            try {
                windowManager.updateViewLayout(view, params)
            } catch (_: IllegalArgumentException) {
            }
        }
    }

    private fun applyTextStyle(view: TextView) {
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, prefs.fontSizeSp.toFloat())
        view.setTextColor(prefs.textColor)
        view.alpha = prefs.opacityPercent / 100f

        if (prefs.dropShadow) {
            view.setShadowLayer(6f, 2f, 2f, Color.argb(210, 0, 0, 0))
        } else {
            view.setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
        }
    }

    private fun populateLayoutParams(params: WindowManager.LayoutParams) {
        val marginPx = dpToPx(prefs.marginDp)
        params.gravity = prefs.computeGravity()
        params.x = if (prefs.posLeft || prefs.posRight) marginPx else 0
        params.y = if (prefs.posTop || prefs.posBottom) marginPx else 0
    }

    private fun updateClockText() {
        clockView?.text = timeFormat.format(Date())
    }

    private fun removeOverlay() {
        val view = clockView
        if (view != null && overlayAdded) {
            try {
                windowManager.removeView(view)
            } catch (_: IllegalArgumentException) {
            }
        }
        overlayAdded = false
        clockView = null
        layoutParams = null
    }

    private fun registerTimeReceiver() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        ContextCompat.registerReceiver(
            this,
            timeReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        receiverRegistered = true
    }

    private fun unregisterTimeReceiver() {
        if (!receiverRegistered) return
        try {
            unregisterReceiver(timeReceiver)
        } catch (_: IllegalArgumentException) {
            // Receiver was already unregistered.
        }
        receiverRegistered = false
    }

    private fun dpToPx(dp: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            dp.toFloat(),
            resources.displayMetrics
        ).toInt()
    }

    companion object {
        const val ACTION_UPDATE = "com.mainmeister.tvclock.ACTION_UPDATE"
        const val ACTION_SYNC = "com.mainmeister.tvclock.ACTION_SYNC"
        const val ACTION_STOP = "com.mainmeister.tvclock.ACTION_STOP"
        const val ACTION_STATE_CHANGED = "com.mainmeister.tvclock.ACTION_STATE_CHANGED"
        private const val CHANNEL_ID = "tv_clock_overlay"
        private const val NOTIF_ID = 1001
    }
}
