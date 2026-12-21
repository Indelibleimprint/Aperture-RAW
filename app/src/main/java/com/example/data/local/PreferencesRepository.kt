package com.example.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.apertureDataStore by preferencesDataStore(name = "aperture_prefs")

data class UserPreferences(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val dynamicColor: Boolean = true,
    val showHistogram: Boolean = true,
    val showClipping: Boolean = false,
    val updateSource: String = "",
    val lastUpdateCheckMillis: Long = 0L,
    val lastGreetingIndex: Int = -1,
)

class PreferencesRepository(private val context: Context) {
    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val SHOW_HISTOGRAM = booleanPreferencesKey("show_histogram")
        val SHOW_CLIPPING = booleanPreferencesKey("show_clipping")
        val UPDATE_SOURCE = stringPreferencesKey("update_source")
        val LAST_UPDATE_CHECK = longPreferencesKey("last_update_check")
        val LAST_GREETING_INDEX = intPreferencesKey("last_greeting_index")
    }

    val preferences: Flow<UserPreferences> = context.apertureDataStore.data.map { prefs ->
        val mode = prefs[Keys.THEME_MODE]?.let { name ->
            runCatching { ThemeMode.valueOf(name) }.getOrNull()
        } ?: ThemeMode.DARK
        UserPreferences(
            themeMode = mode,
            dynamicColor = prefs[Keys.DYNAMIC_COLOR] ?: true,
            showHistogram = prefs[Keys.SHOW_HISTOGRAM] ?: true,
            showClipping = prefs[Keys.SHOW_CLIPPING] ?: false,
            updateSource = prefs[Keys.UPDATE_SOURCE].orEmpty(),
            lastUpdateCheckMillis = prefs[Keys.LAST_UPDATE_CHECK] ?: 0L,
            lastGreetingIndex = prefs[Keys.LAST_GREETING_INDEX] ?: -1,
        )
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.apertureDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        context.apertureDataStore.edit { it[Keys.DYNAMIC_COLOR] = enabled }
    }

    suspend fun setShowHistogram(show: Boolean) {
        context.apertureDataStore.edit { it[Keys.SHOW_HISTOGRAM] = show }
    }

    suspend fun setShowClipping(show: Boolean) {
        context.apertureDataStore.edit { it[Keys.SHOW_CLIPPING] = show }
    }

    suspend fun setUpdateSource(source: String) {
        context.apertureDataStore.edit { it[Keys.UPDATE_SOURCE] = source.trim() }
    }

    suspend fun setLastUpdateCheckMillis(timestampMillis: Long) {
        context.apertureDataStore.edit { it[Keys.LAST_UPDATE_CHECK] = timestampMillis }
    }

    suspend fun setLastGreetingIndex(index: Int) {
        context.apertureDataStore.edit { it[Keys.LAST_GREETING_INDEX] = index }
    }
}
