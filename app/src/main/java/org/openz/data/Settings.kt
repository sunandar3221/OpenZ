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
    val language: String = "auto"
) {
    companion object {
        fun read(p: SharedPreferences): Settings = Settings(
            showHidden = p.getBoolean("showHidden", false),
            sortBy = runCatching { SortBy.valueOf(p.getString("sortBy", "NAME")!!) }.getOrDefault(SortBy.NAME),
            ascending = p.getBoolean("ascending", true),
            amoled = p.getBoolean("amoled", false),
            confirmDelete = p.getBoolean("confirmDelete", true),
            compressionLevel = p.getInt("level", 6),
            viewMode = runCatching { ViewMode.valueOf(p.getString("viewMode", "DETAILED")!!) }.getOrDefault(ViewMode.DETAILED),
            language = p.getString("language", "auto") ?: "auto"
        )
    }

    fun write(p: SharedPreferences) {
        p.edit()
            .putBoolean("showHidden", showHidden)
            .putString("sortBy", sortBy.name)
            .putBoolean("ascending", ascending)
            .putBoolean("amoled", amoled)
            .putBoolean("confirmDelete", confirmDelete)
            .putInt("level", compressionLevel)
            .putString("viewMode", viewMode.name)
            .putString("language", language)
            .apply()
    }
}
