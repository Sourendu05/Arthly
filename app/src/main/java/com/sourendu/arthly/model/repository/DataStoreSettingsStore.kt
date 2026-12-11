package com.sourendu.arthly.model.repository

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.sourendu.arthly.model.domain.AppSettings
import com.sourendu.arthly.model.domain.SettingsStore
import com.sourendu.arthly.model.domain.ThemeMode
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

// One DataStore per file for the whole process.
private val Context.settingsDataStore by preferencesDataStore(name = "settings")

@Singleton
class DataStoreSettingsStore @Inject constructor(
    @ApplicationContext private val context: Context
) : SettingsStore {

    private val appLock = booleanPreferencesKey("app_lock")
    private val hideInRecents = booleanPreferencesKey("hide_in_recents")
    private val theme = stringPreferencesKey("theme")

    override val settings: Flow<AppSettings> = context.settingsDataStore.data
        // An unreadable file falls back to the defaults rather than stopping the app.
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            AppSettings(
                isAppLockEnabled = prefs[appLock] ?: false,
                hideInRecents = prefs[hideInRecents] ?: false,
                themeMode = ThemeMode.entries.firstOrNull { it.name == prefs[theme] } ?: ThemeMode.SYSTEM
            )
        }

    override suspend fun setAppLockEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[appLock] = enabled }
    }

    override suspend fun setHideInRecents(enabled: Boolean) {
        context.settingsDataStore.edit { it[hideInRecents] = enabled }
    }

    override suspend fun setThemeMode(mode: ThemeMode) {
        context.settingsDataStore.edit { it[theme] = mode.name }
    }
}
