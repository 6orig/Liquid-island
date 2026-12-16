package com.liquidisland

import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** Quick Settings tile: toggle the island from the notification shade. */
class IslandTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        val t = qsTile ?: return
        val prefs = Prefs(this)
        t.state = if (prefs.b("enabled") && IslandService.running) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= 29) t.subtitle = if (t.state == Tile.STATE_ACTIVE) "Island on" else "Island off"
        t.label = "Liquid Island"
        t.icon = Icon.createWithResource(this, R.drawable.ic_tile)
        t.updateTile()
    }

    override fun onClick() {
        super.onClick()
        val prefs = Prefs(this)
        val on = !prefs.b("enabled")
        prefs.setB("enabled", on)
        if (on && Settings.canDrawOverlays(this)) {
            try {
                val i = Intent(this, IslandService::class.java)
                IslandService.peekOnNext = 6
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i)
            } catch (e: Exception) {
            }
        } else if (!on) {
            stopService(Intent(this, IslandService::class.java))
        } else {
            // Need overlay permission: open the app
            val i = Intent(this, MainActivity::class.java)
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivityAndCollapse(i)
        }
        val t = qsTile
        if (t != null) {
            t.state = if (prefs.b("enabled")) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            t.label = "Liquid Island"
            t.icon = Icon.createWithResource(this, R.drawable.ic_tile)
            t.updateTile()
        }
    }
}
