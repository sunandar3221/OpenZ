package org.openz.data

import android.content.SharedPreferences
import org.openz.core.fs.SortBy

enum class ViewMode { DETAILED, COMPACT, GRID }

data class Settings(
    val showHidden: Boolean = false,
    val sortBy: SortBy = SortBy.NAME,
    val ascending: Boolean = true,
    val amoled: Boolean = false,
    val confirmDelete: Boolean = true,
    val compressionLevel: Int = 6,
    val viewMode: ViewMode = ViewMode.DETAILED,
    val language: String = "auto",
    val favorites: Set<String> = emptySet()
) {
    companion object {
        // sortBy and ascending always reset to default on app restart.
        fun read(p: SharedPreferences): Settings = Settings(
            showHidden = p.getBoolean("showHidden", false),
            sortBy = SortBy.NAME,
            ascending = true,
            amoled = p.getBoolean("amoled", false),
            confirmDelete = p.getBoolean("confirmDelete", true),
            compressionLevel = p.getInt("level", 6),
            viewMode = runCatching { ViewMode.valueOf(p.getString("viewMode", "DETAILED")!!) }.getOrDefault(ViewMode.DETAILED),
            language = p.getString("language", "auto") ?: "auto",
            favorites = p.getStringSet("favorites", emptySet())?.toSet() ?: emptySet()
        )
    }

    fun write(p: SharedPreferences) {
        p.edit()
            .putBoolean("showHidden", showHidden)
            .putBoolean("amoled", amoled)
            .putBoolean("confirmDelete", confirmDelete)
            .putInt("level", compressionLevel)
            .putString("viewMode", viewMode.name)
            .putString("language", language)
            .putStringSet("favorites", favorites)
            .apply()
    }
}
