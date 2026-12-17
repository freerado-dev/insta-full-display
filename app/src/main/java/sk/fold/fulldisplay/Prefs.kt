package sk.fold.fulldisplay

import android.content.Context
import android.content.SharedPreferences

object Prefs {
    const val APPS = "apps"
    const val AUTO = "auto"
    const val SCALE_INNER = "scale_inner"
    const val SCALE_COVER = "scale_cover"
    const val POS_Y = "pos_y"
    const val BTN_X = "btn_x"
    const val BTN_Y = "btn_y"

    const val DEF_SCALE = 1.35f
    const val DEF_POS_Y = 0.46f

    val DEFAULT_APPS = setOf(
        "com.instagram.android",
        "com.zhiliaoapp.musically",   // TikTok
        "com.ss.android.ugc.trill",   // TikTok (iná verzia)
        "com.facebook.katana",        // Facebook
    )

    fun get(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun apps(p: SharedPreferences): Set<String> =
        p.getStringSet(APPS, null) ?: DEFAULT_APPS

    fun setApp(p: SharedPreferences, pkg: String, on: Boolean) {
        val s = apps(p).toMutableSet()
        if (on) s.add(pkg) else s.remove(pkg)
        p.edit().putStringSet(APPS, s).apply()
    }
}
