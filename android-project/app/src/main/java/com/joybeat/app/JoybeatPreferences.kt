package com.joybeat.app

import android.content.Context
import android.content.SharedPreferences

enum class ThemeMode(val label: String) {
    DAY("Day"),
    NIGHT("Night"),
    DARK("Dark")
}

class JoybeatPreferences(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getThemeMode(): ThemeMode {
        val raw = prefs.getString(KEY_THEME_MODE, ThemeMode.DAY.name)
        return runCatching { ThemeMode.valueOf(raw ?: ThemeMode.DAY.name) }
            .getOrDefault(ThemeMode.DAY)
    }

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.name).apply()
    }

    fun isAutoSlideEnabled(): Boolean {
        return prefs.getBoolean(KEY_AUTO_SLIDE, true)
    }

    fun setAutoSlideEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_SLIDE, enabled).apply()
    }

    fun isVerticalDeviceLayout(): Boolean {
        return prefs.getBoolean(KEY_VERTICAL_DECK, false)
    }

    fun setVerticalDeviceLayout(vertical: Boolean) {
        prefs.edit().putBoolean(KEY_VERTICAL_DECK, vertical).apply()
    }

    fun saveCustomAlias(deviceKey: String, alias: String) {
        prefs.edit().putString("alias_$deviceKey", alias.trim()).apply()
    }

    fun getCustomAlias(deviceKey: String): String {
        return prefs.getString("alias_$deviceKey", "").orEmpty()
    }

    companion object {
        private const val PREFS_NAME = "joybeat_preferences"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_AUTO_SLIDE = "auto_slide_enabled"
        private const val KEY_VERTICAL_DECK = "vertical_device_layout"
    }
}
