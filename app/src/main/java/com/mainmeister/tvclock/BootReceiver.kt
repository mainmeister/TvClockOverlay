package com.mainmeister.tvclock

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.core.content.ContextCompat

class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            return
        }

        val prefs = ClockPrefs(context)
        if (prefs.autoStartOnBoot &&
            (prefs.apiEnabled || (prefs.overlayEnabled && Settings.canDrawOverlays(context)))
        ) {
            val serviceIntent = Intent(context, ClockOverlayService::class.java).apply {
                this.action = ClockOverlayService.ACTION_SYNC
            }
            ContextCompat.startForegroundService(context, serviceIntent)
        }
    }
}
