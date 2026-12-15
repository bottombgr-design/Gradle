package org.netplatform.android.app

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import org.netplatform.core.common.ThemeMode

class ThemePreferenceRepository(private val dataStore: DataStore<Preferences>) {
    val themeMode: Flow<ThemeMode> = dataStore.data
        // An unreadable preferences file must not stop the app from starting.
        .catch { error -> if (error is IOException) emit(emptyPreferences()) else throw error }
        .map { ThemeMode.fromStorageValue(it[THEME_MODE]) }

    suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { it[THEME_MODE] = mode.storageValue }
    }

    private companion object {
        val THEME_MODE = stringPreferencesKey("theme_mode")
    }
}
