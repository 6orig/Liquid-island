package com.liquidisland

import android.content.Context

/**
 * Which apps the island listens to. The built-in presets are shown as a
 * checklist in the settings screen; anything else can be turned on with
 * [Prefs] "anyPlayer".
 */
object AppMatcher {
    data class Preset(val label: String, val pkg: String, val kind: Kind)

    enum class Kind { MUSIC, VIDEO, MESSAGING, MAPS, CLOCK }

    val PRESETS: List<Preset> = listOf(
        Preset("Spotify", "com.spotify.music", Kind.MUSIC),
        Preset("Lark Player", "com.dywx.larkplayer", Kind.MUSIC),
        Preset("YouTube Music", "com.google.android.apps.youtube.music", Kind.MUSIC),
        Preset("YouTube", "com.google.android.youtube", Kind.VIDEO),
        Preset("SoundCloud", "com.soundcloud.android", Kind.MUSIC),
        Preset("Anghami", "com.anghami", Kind.MUSIC),
        Preset("Deezer", "deezer.android.app", Kind.MUSIC),
        Preset("VLC", "org.videolan.vlc", Kind.MUSIC),
        Preset("Mi Music", "com.miui.player", Kind.MUSIC),
        Preset("Netflix", "com.netflix.mediaclient", Kind.VIDEO),
        Preset("Shahid", "com.shahid.mbc", Kind.VIDEO),
        Preset("Telegram", "org.telegram.messenger", Kind.MESSAGING),
        Preset("WhatsApp", "com.whatsapp", Kind.MESSAGING),
        Preset("Messenger", "com.facebook.orca", Kind.MESSAGING),
        Preset("Instagram", "com.instagram.android", Kind.MESSAGING),
        Preset("TikTok", "com.zhiliaoapp.musically", Kind.MESSAGING),
        Preset("Snapchat", "com.snapchat.android", Kind.MESSAGING),
        Preset("X", "com.twitter.android", Kind.MESSAGING),
        Preset("Google Maps", "com.google.android.apps.maps", Kind.MAPS),
        Preset("Waze", "com.waze", Kind.MAPS),
        Preset("Careem", "com.careem.acma", Kind.MAPS),
        Preset("Uber", "com.ubercab", Kind.MAPS),
        Preset("Google Clock", "com.google.android.deskclock", Kind.CLOCK),
        Preset("Mi Clock", "com.android.deskclock", Kind.CLOCK),
        Preset("Xiaomi Clock", "com.miui.deskclock", Kind.CLOCK),
        Preset("Samsung Clock", "com.sec.android.app.clockpackage", Kind.CLOCK)
    )

    /** Extra "optimized apps" the user added by package name. */
    fun extra(prefs: Prefs): Set<String> =
        prefs.s("extraApps").split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()

    fun key(pkg: String): String = "app_" + pkg.replace('.', '_')

    fun enabled(prefs: Prefs): Set<String> {
        val out = HashSet<String>()
        for (p in PRESETS) {
            if (prefs.b(key(p.pkg))) out.add(p.pkg)
        }
        // legacy defaults from the previous settings screen
        if (prefs.b("spotify")) out.add("com.spotify.music")
        if (prefs.b("lark")) out.add("com.dywx.larkplayer")
        out.addAll(extra(prefs))
        return out
    }

    fun setEnabled(prefs: Prefs, pkg: String, on: Boolean) {
        prefs.setB(key(pkg), on)
        if (pkg == "com.spotify.music") prefs.setB("spotify", on)
        if (pkg == "com.dywx.larkplayer") prefs.setB("lark", on)
    }

    fun isEnabled(prefs: Prefs, pkg: String): Boolean = enabled(prefs).contains(pkg)

    fun allowedPlayer(prefs: Prefs, pkg: String): Boolean {
        if (prefs.b("anyPlayer")) return true
        val on = enabled(prefs)
        if (on.contains(pkg)) return true
        // A player that isn't in the list still works if it is the default only when
        // "any player" is on; otherwise filter by the list.
        return false
    }

    fun appLabel(ctx: Context, pkg: String): String {
        PRESETS.firstOrNull { it.pkg == pkg }?.let { return it.label }
        return try {
            val pm = ctx.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        } catch (e: Exception) {
            pkg.substringAfterLast('.')
        }
    }

    fun kindOf(pkg: String): Kind? = PRESETS.firstOrNull { it.pkg == pkg }?.kind
}
