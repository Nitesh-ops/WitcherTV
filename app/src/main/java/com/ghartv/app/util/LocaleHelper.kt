package com.ghartv.app.util

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import com.ghartv.app.data.PrefsManager
import java.util.Locale

/**
 * Reliable in-app locale switcher for English ("en") and Hindi ("hi").
 * Works across Android 5.0 (API 21) through Android 14+ (API 34+),
 * including Xiaomi Mi TV 4A (Android TV 8.1/9/10/11).
 */
object LocaleHelper {

    const val LANG_ENGLISH = "en"
    const val LANG_HINDI = "hi"

    fun wrap(base: Context): Context {
        val lang = PrefsManager(base).appLanguage
        return updateResources(base, lang)
    }

    fun applyLocale(context: Context) {
        val lang = PrefsManager(context).appLanguage
        val locale = Locale(lang)
        Locale.setDefault(locale)
        val res = context.resources
        val config = Configuration(res.configuration)
        config.setLocale(locale)
        config.setLayoutDirection(locale)
        @Suppress("DEPRECATION")
        res.updateConfiguration(config, res.displayMetrics)
    }

    private fun updateResources(context: Context, language: String): Context {
        val locale = Locale(language)
        Locale.setDefault(locale)
        val config = Configuration(context.resources.configuration)
        config.setLocale(locale)
        config.setLayoutDirection(locale)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            context.createConfigurationContext(config)
        } else {
            @Suppress("DEPRECATION")
            context.resources.updateConfiguration(config, context.resources.displayMetrics)
            context
        }
    }
}
