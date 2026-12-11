package com.sourendu.arthly.model.domain

import kotlinx.coroutines.flow.Flow

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Device preferences. They are not ledger data, so they live outside the database. */
data class AppSettings(
    val isAppLockEnabled: Boolean = false,
    /** Hides the app's content in Recents and blocks screenshots. */
    val hideInRecents: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.SYSTEM
)

interface SettingsStore {
    val settings: Flow<AppSettings>
    suspend fun setAppLockEnabled(enabled: Boolean)
    suspend fun setHideInRecents(enabled: Boolean)
    suspend fun setThemeMode(mode: ThemeMode)
}
