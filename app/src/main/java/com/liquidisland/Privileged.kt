package com.liquidisland

import android.os.Handler
import android.os.Looper

/** Grants the app its permissions through root. */
object Privileged {

    fun commands(pkg: String) = listOf(
        "appops set $pkg SYSTEM_ALERT_WINDOW allow",
        "cmd notification allow_listener $pkg/$pkg.MediaListenerService",
        "pm grant $pkg android.permission.POST_NOTIFICATIONS",
        "appops set $pkg RUN_ANY_IN_BACKGROUND allow",
        "dumpsys deviceidle whitelist +$pkg"
    )

    /** Same as [commands] but starts with `id` so the output reveals whether su really ran as root. */
    fun rootCommands(pkg: String) = listOf("id") + commands(pkg)

    /** Runs `su -c id` on a background thread and reports whether root is granted. */
    fun checkRoot(cb: (Boolean, String) -> Unit) {
        Thread {
            var ok = false
            var info = ""
            try {
                val p = ProcessBuilder("su", "-c", "id").redirectErrorStream(true).start()
                val o = p.inputStream.bufferedReader().readText().trim()
                val code = p.waitFor()
                ok = code == 0 && o.contains("uid=0")
                info = o
            } catch (e: Exception) {
                info = "Root unavailable: ${e.message}"
            }
            Handler(Looper.getMainLooper()).post { cb(ok, info) }
        }.start()
    }

    /** Runs shell commands through `su -c` on a background thread. */
    fun runRoot(cmds: List<String>, cb: (String) -> Unit) {
        Thread {
            val result = try {
                val p = ProcessBuilder("su", "-c", cmds.joinToString("; "))
                    .redirectErrorStream(true).start()
                val o = p.inputStream.bufferedReader().readText()
                p.waitFor()
                o
            } catch (e: Exception) {
                "Root unavailable: ${e.message}"
            }
            Handler(Looper.getMainLooper()).post { cb(result.trim()) }
        }.start()
    }
}
