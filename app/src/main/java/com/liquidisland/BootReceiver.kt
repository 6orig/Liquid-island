package com.liquidisland

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (Prefs(context).b("enabled") && Settings.canDrawOverlays(context)) {
            try {
                if (android.os.Build.VERSION.SDK_INT >= 26) context.startForegroundService(Intent(context, IslandService::class.java)) else context.startService(Intent(context, IslandService::class.java))
            } catch (e: Exception) {
            }
        }
    }
}
