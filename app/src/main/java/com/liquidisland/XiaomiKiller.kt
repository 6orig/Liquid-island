package com.liquidisland

import android.content.Context
import android.os.Build

/**
 * Hides the system "Hyper Island" / "Super Island" on Xiaomi HyperOS and MIUI.
 *
 * Two mechanisms, both only used after root is granted:
 *  1. System properties (what the community Magisk module does):
 *       persist.sys.feature.island=false
 *       feature.island.debug=false
 *  2. Per-app "Notification spotlight" disabled through the MIUI notification
 *     usage provider:  content://com.miui.notification.notificationUsage
 *
 * The island writes the properties live and creates a tiny Magisk/KernelSU
 * module so they survive reboots. Restarting SystemUI is MANUAL: the app never
 * runs `killall com.android.systemui` on its own. The user taps the
 * "Restart SystemUI" button (see [restartSystemUi]) when they want the change
 * to take effect.
 */
object XiaomiKiller {

    fun isXiaomi(): Boolean {
        val m = Build.MANUFACTURER.lowercase()
        val b = Build.BRAND.lowercase()
        return m.contains("xiaomi") || m.contains("redmi") || m.contains("poco") ||
            b.contains("xiaomi") || b.contains("redmi") || b.contains("poco")
    }

    fun isHyperOs(): Boolean = isXiaomi()

    const val MODULE_ID = "liquid-island-curtain"

    /** Shell snippet that persists the disable-property across reboots via a Magisk module. */
    fun moduleScript(): String = """
        MOD=/data/adb/modules/$MODULE_ID
        mkdir -p ${'$'}MOD
        echo "id=$MODULE_ID" > ${'$'}MOD/module.prop
        echo "name=Liquid Island - hide Hyper Island" >> ${'$'}MOD/module.prop
        echo "version=1.0" >> ${'$'}MOD/module.prop
        echo "versionCode=1" >> ${'$'}MOD/module.prop
        echo "author=Liquid Island" >> ${'$'}MOD/module.prop
        echo "description=Disables Xiaomi Super Island so Liquid Island can take its place" >> ${'$'}MOD/module.prop
        printf 'persist.sys.feature.island=false\nfeature.island.debug=false\n' > ${'$'}MOD/system.prop
    """.trimIndent()

    /**
     * Commands that write the properties live and install the persistence module.
     * NOTE: SystemUI is intentionally NOT restarted here — that is a manual step
     * the user triggers with the Restart SystemUI button.
     */
    fun disableCommands(): List<String> = listOf(
        "setprop persist.sys.feature.island false 2>/dev/null; " +
            "setprop feature.island.debug false 2>/dev/null; " +
            "command -v resetprop >/dev/null 2>&1 && resetprop persist.sys.feature.island false; " +
            "command -v resetprop >/dev/null 2>&1 && resetprop feature.island.debug false; true",
        moduleScript()
    )

    /** Restores the original system behaviour. SystemUI restart stays manual. */
    fun restoreCommands(): List<String> = listOf(
        "setprop persist.sys.feature.island true 2>/dev/null; " +
            "setprop feature.island.debug true 2>/dev/null; " +
            "command -v resetprop >/dev/null 2>&1 && resetprop persist.sys.feature.island true; " +
            "command -v resetprop >/dev/null 2>&1 && resetprop feature.island.debug true; true",
        "rm -rf /data/adb/modules/$MODULE_ID 2>/dev/null; true"
    )

    /**
     * The manual "Restart SystemUI" action. Only called from the explicit button
     * in the app, never automatically.
     */
    fun restartSystemUi(): String = "killall com.android.systemui 2>/dev/null; true"

    /** Softer restart for ROMs where killall is blocked. */
    fun softRestartSystemUi(): String = "pkill -f com.android.systemui 2>/dev/null; true"

    /** Is the persistence module installed? */
    fun moduleCheckCommand(): String = "test -f /data/adb/modules/$MODULE_ID/system.prop && echo module=installed || echo module=absent"

    /** Removes only the Magisk module (used when root was uninstalled). */
    fun removeModuleCommand(): String = "rm -rf /data/adb/modules/$MODULE_ID 2>/dev/null; true"

    /**
     * Shell loop that switches off the "Super Island / Notification spotlight"
     * switch for every installed app through the MIUI provider. Settings only
     * report an error when an app doesn't support the feature, so the loop
     * simply ignores failures.
     */
    fun spotlightCommands(): List<String> = listOf(
        "for p in ${'$'}(pm list packages 2>/dev/null | sed 's/^package://'); do " +
            "content call --uri content://com.miui.notification.notificationUsage --method setShowFocus " +
            "--extra package:s:${'$'}p --extra canShowFocus:b:false >/dev/null 2>&1; done; true"
    )

    /** Diagnostics: the current values of the two properties + module state. */
    fun statusCommand(): String =
        "echo persist.sys.feature.island=${'$'}(getprop persist.sys.feature.island); " +
            "echo feature.island.debug=${'$'}(getprop feature.island.debug); " +
            "test -f /data/adb/modules/$MODULE_ID/system.prop && echo module=installed || echo module=absent"

    fun enabledFlag(ctx: Context): Boolean = Prefs(ctx).b("killXiaomi")
}
