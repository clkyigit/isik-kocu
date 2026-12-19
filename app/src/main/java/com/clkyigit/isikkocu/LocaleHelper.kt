package com.clkyigit.isikkocu

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/** Uygulama içi dil seçimi (TR / EN). Seçim yoksa telefonun dili kullanılır. */
object LocaleHelper {
    private const val PREFS = "app"
    private const val KEY = "lang"

    fun wrap(base: Context): Context {
        var tag = base.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            // Sistem ayarlarından seçilen uygulama dili önceliklidir
            val sys = base.getSystemService(android.app.LocaleManager::class.java)?.applicationLocales
            if (sys != null && !sys.isEmpty) tag = sys[0].toLanguageTag()
        }
        if (tag == null) return base
        val locale = Locale.forLanguageTag(tag)
        Locale.setDefault(locale)
        val cfg = Configuration(base.resources.configuration)
        cfg.setLocale(locale)
        return base.createConfigurationContext(cfg)
    }

    fun set(activity: Activity, tag: String) {
        activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, tag).commit()
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            // Android 13+: sistemin uygulama dili (Ayarlar > Uygulamalar > NaysPic > Dil ile de değişir)
            val lm = activity.getSystemService(android.app.LocaleManager::class.java)
            val target = android.os.LocaleList.forLanguageTags(tag)
            if (lm != null && lm.applicationLocales != target) {
                lm.applicationLocales = target // sistem ekranı yeniden oluşturur
                return
            }
        }
        activity.recreate()
    }
}
