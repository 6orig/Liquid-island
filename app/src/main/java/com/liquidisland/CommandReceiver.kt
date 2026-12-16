package com.liquidisland

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings

/**
 * Automation API — control Liquid Island from Tasker, MacroDroid, adb or any
 * other automation tool with a plain broadcast:
 *
 *   adb shell am broadcast -a com.liquidisland.CONTROL --es cmd demo
 *
 * Supported commands:
 *   toggle          turn the island on/off
 *   enable          start the island
 *   disable         stop the island
 *   demo            play the 60 s demo
 *   peek            expand the island for 4 seconds
 *   song            play a random song from the built-in Liquid Radio library
 *   song:N          play demo song N (1..32)
 *   restartui       restart SystemUI (root, manual action only)
 *   hidexiaomi      disable Xiaomi Hyper Island (root)
 *   showxiaomi      restore Xiaomi Hyper Island (root)
 */
class CommandReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val prefs = Prefs(context)
        val cmd = (intent.getStringExtra("cmd") ?: intent.action ?: "").trim().lowercase()
        val app = context.applicationContext

        fun start(action: String?) {
            val i = Intent(app, IslandService::class.java)
            if (action != null) i.action = action
            try {
                if (Build.VERSION.SDK_INT >= 26) app.startForegroundService(i) else app.startService(i)
            } catch (e: Exception) {
            }
        }

        when {
            cmd == "toggle" -> {
                prefs.setB("enabled", !prefs.b("enabled"))
                if (prefs.b("enabled") && Settings.canDrawOverlays(app)) start(null)
                else app.stopService(Intent(app, IslandService::class.java))
            }
            cmd == "enable" -> {
                prefs.setB("enabled", true)
                if (Settings.canDrawOverlays(app)) start(null)
            }
            cmd == "disable" -> {
                prefs.setB("enabled", false)
                app.stopService(Intent(app, IslandService::class.java))
            }
            cmd == "demo" -> {
                IslandService.peekOnNext = 7
                start(IslandService.ACTION_DEMO_LONG)
            }
            cmd == "peek" -> {
                IslandService.peekOnNext = 4
                start(null)
            }
            cmd == "song" -> {
                IslandService.peekOnNext = 7
                val i = Intent(app, IslandService::class.java)
                i.action = IslandService.ACTION_DEMO_SONG
                i.putExtra(IslandService.EXTRA_SONG, DemoLibrary.randomIndex())
                try {
                    if (Build.VERSION.SDK_INT >= 26) app.startForegroundService(i) else app.startService(i)
                } catch (e: Exception) {
                }
            }
            cmd.startsWith("song:") -> {
                val n = cmd.removePrefix("song:").toIntOrNull() ?: 1
                IslandService.peekOnNext = 7
                val i = Intent(app, IslandService::class.java)
                i.action = IslandService.ACTION_DEMO_SONG
                i.putExtra(IslandService.EXTRA_SONG, n)
                try {
                    if (Build.VERSION.SDK_INT >= 26) app.startForegroundService(i) else app.startService(i)
                } catch (e: Exception) {
                }
            }
            cmd == "restartui" -> Privileged.runRoot(listOf(XiaomiKiller.restartSystemUi())) { }
            cmd == "hidexiaomi" -> {
                prefs.setB("killXiaomi", true)
                Privileged.runRoot(XiaomiKiller.disableCommands()) { }
            }
            cmd == "showxiaomi" -> {
                prefs.setB("killXiaomi", false)
                Privileged.runRoot(XiaomiKiller.restoreCommands()) { }
            }
        }
    }
}
