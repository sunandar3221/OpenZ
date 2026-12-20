package org.openz.data

import android.content.SharedPreferences
import org.openz.core.fs.SortBy

enum class ViewMode { DETAILED, COMPACT, GRID }

enum class ThemeMode { SYSTEM, LIGHT, DARK, AMOLED }

data class Settings(
    val showHidden: Boolean = false,
    val sortBy: SortBy = SortBy.NAME,
    val ascending: Boolean = true,
    val amoled: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.DARK,
    val confirmDelete: Boolean = true,
    val compressionLevel: Int = 6,
    val viewMode: ViewMode = ViewMode.DETAILED,
    val language: String = "auto",
    val favorites: Set<String> = emptySet(),
    val savedPasswords: Set<String> = emptySet(),
    val onboardingDone: Boolean = false,
    val autoCleanCache: Boolean = true
) {
    companion object {
        // sortBy and ascending always reset to default on app restart.
        fun read(p: SharedPreferences): Settings {
            val legacyAmoled = p.getBoolean("amoled", false)
            val savedTheme = p.getString("themeMode", null)
            val theme = if (savedTheme != null) {
                runCatching { ThemeMode.valueOf(savedTheme) }.getOrDefault(ThemeMode.DARK)
            } else if (legacyAmoled) {
                ThemeMode.AMOLED
            } else {
                ThemeMode.DARK
            }
            return Settings(
                showHidden = p.getBoolean("showHidden", false),
                sortBy = SortBy.NAME,
                ascending = true,
                amoled = theme == ThemeMode.AMOLED,
                themeMode = theme,
                confirmDelete = p.getBoolean("confirmDelete", true),
                compressionLevel = p.getInt("level", 6),
                viewMode = runCatching { ViewMode.valueOf(p.getString("viewMode", "DETAILED")!!) }.getOrDefault(ViewMode.DETAILED),
                language = p.getString("language", "auto") ?: "auto",
                favorites = p.getStringSet("favorites", emptySet())?.toSet() ?: emptySet(),
                savedPasswords = p.getStringSet("saved_passwords", emptySet())?.toSet() ?: emptySet(),
                onboardingDone = p.getBoolean("onboarding_done", false),
                autoCleanCache = p.getBoolean("auto_clean_cache", true)
            )
        }
    }

    fun write(p: SharedPreferences) {
        p.edit()
            .putBoolean("showHidden", showHidden)
            .putBoolean("amoled", themeMode == ThemeMode.AMOLED)
            .putString("themeMode", themeMode.name)
            .putBoolean("confirmDelete", confirmDelete)
            .putInt("level", compressionLevel)
            .putString("viewMode", viewMode.name)
            .putString("language", language)
            .putStringSet("favorites", favorites)
            .putStringSet("saved_passwords", savedPasswords)
            .putBoolean("onboarding_done", onboardingDone)
            .putBoolean("auto_clean_cache", autoCleanCache)
            .apply()
    }
}
