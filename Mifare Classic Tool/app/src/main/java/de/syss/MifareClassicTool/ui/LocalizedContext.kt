package de.syss.MifareClassicTool.ui

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import androidx.appcompat.app.AppCompatDelegate
import java.util.Locale

/**
 * Returns a context whose resources follow AppCompat's per-app language.
 *
 * Android keeps the Application/base context resources on the system locale after
 * an in-app language change. ViewModels and Compose Context.getString() calls that
 * use that base context therefore leak the system language. Resolve strings through
 * a configuration context built from the explicitly selected app locale instead.
 */
internal fun Context.localizedAppContext(): Context {
    val locales = AppCompatDelegate.getApplicationLocales()
    if (locales.isEmpty) return this
    val config = Configuration(resources.configuration)
    val tags = locales.toLanguageTags()
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
        config.setLocales(LocaleList.forLanguageTags(tags))
    } else {
        @Suppress("DEPRECATION")
        config.setLocale(Locale.forLanguageTag(tags.substringBefore(',')))
    }
    return createConfigurationContext(config)
}
