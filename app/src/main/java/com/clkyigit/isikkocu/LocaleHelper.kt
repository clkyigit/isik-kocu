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
        val tag = base.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null) ?: return base
        val locale = Locale.forLanguageTag(tag)
        Locale.setDefault(locale)
        val cfg = Configuration(base.resources.configuration)
        cfg.setLocale(locale)
        return base.createConfigurationContext(cfg)
    }

    fun set(activity: Activity, tag: String) {
        activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, tag).apply()
        activity.recreate()
    }
}
