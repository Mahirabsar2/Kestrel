package com.kestrel.app.settings

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat

class LocaleSettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("kestrel_locale_settings", Context.MODE_PRIVATE)

    fun language(): String = prefs.getString("language", "system") ?: "system"

    fun setLanguage(language: String) {
        require(language in setOf("system", "en", "bn", "ar", "hi"))
        prefs.edit().putString("language", language).apply()
        apply()
    }

    fun apply() {
        val selected = language()
        val locales = if (selected == "system") LocaleListCompat.getEmptyLocaleList()
            else LocaleListCompat.forLanguageTags(selected)
        AppCompatDelegate.setApplicationLocales(locales)
    }
}
