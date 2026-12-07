package com.example.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "ninedm_settings")

enum class ThemeMode {
    DARK,
    LIGHT
}

enum class AccentPreset(val label: String, val hexColor: Long) {
    CYAN("Ciano", 0xFF00E5FF),
    EMERALD("Esmeralda", 0xFF10B981),
    CORAL("Coral", 0xFFFF6D3F),
    VIOLET("Violeta", 0xFFA855F7),
    AMBER("Âmbar", 0xFFF59E0B)
}

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val accentPreset: AccentPreset = AccentPreset.CYAN,
    val compactUi: Boolean = true,
    val wifiOnly: Boolean = false,
    val maxParallelDownloads: Int = 2,
    val filesGridView: Boolean = false
)

class SettingsRepository(private val context: Context) {
    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val ACCENT_PRESET = stringPreferencesKey("accent_preset")
        val COMPACT_UI = booleanPreferencesKey("compact_ui")
        val WIFI_ONLY = booleanPreferencesKey("wifi_only")
        val MAX_PARALLEL = intPreferencesKey("max_parallel")
        val FILES_GRID_VIEW = booleanPreferencesKey("files_grid_view")
    }

    val settingsFlow: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        val themeStr = prefs[Keys.THEME_MODE] ?: ThemeMode.DARK.name
        val theme = runCatching { ThemeMode.valueOf(themeStr) }.getOrDefault(ThemeMode.DARK)
        val accentStr = prefs[Keys.ACCENT_PRESET] ?: AccentPreset.CYAN.name
        val accent = runCatching { AccentPreset.valueOf(accentStr) }.getOrDefault(AccentPreset.CYAN)
        AppSettings(
            themeMode = theme,
            accentPreset = accent,
            compactUi = prefs[Keys.COMPACT_UI] ?: true,
            wifiOnly = prefs[Keys.WIFI_ONLY] ?: false,
            maxParallelDownloads = (prefs[Keys.MAX_PARALLEL] ?: 2).coerceIn(1, 4),
            filesGridView = prefs[Keys.FILES_GRID_VIEW] ?: false
        )
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setAccentPreset(preset: AccentPreset) {
        context.dataStore.edit { it[Keys.ACCENT_PRESET] = preset.name }
    }

    suspend fun setCompactUi(compact: Boolean) {
        context.dataStore.edit { it[Keys.COMPACT_UI] = compact }
    }

    suspend fun setWifiOnly(enabled: Boolean) {
        context.dataStore.edit { it[Keys.WIFI_ONLY] = enabled }
    }

    suspend fun setMaxParallelDownloads(count: Int) {
        context.dataStore.edit { it[Keys.MAX_PARALLEL] = count.coerceIn(1, 4) }
    }

    suspend fun setFilesGridView(grid: Boolean) {
        context.dataStore.edit { it[Keys.FILES_GRID_VIEW] = grid }
    }
}
