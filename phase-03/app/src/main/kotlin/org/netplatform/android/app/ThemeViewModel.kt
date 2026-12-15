package org.netplatform.android.app

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.io.IOException
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.netplatform.core.common.ThemeMode

class ThemeViewModel(private val repository: ThemePreferenceRepository) : ViewModel() {
    /** Null until the stored choice has been read. */
    val themeMode: StateFlow<ThemeMode?> = repository.themeMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun select(mode: ThemeMode) {
        viewModelScope.launch {
            try {
                repository.setThemeMode(mode)
            } catch (error: IOException) {
                // The previous choice stays selected, so the screen remains truthful.
                Log.w("ThemeViewModel", "Could not save the theme choice", error)
            }
        }
    }
}
